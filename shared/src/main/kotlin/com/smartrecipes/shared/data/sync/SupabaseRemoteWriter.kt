package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Envoi PostgREST des écritures en attente (design §7.2, §7.3).
 *
 * - UPSERT : lignes complètes groupées par jeu de colonnes (`upsert(list) { onConflict = "id" }`) ;
 *   un tombstone (`deleted_at` non nul, payload minimal) part en UPDATE, car un INSERT … ON
 *   CONFLICT d'une ligne incomplète violerait les `NOT NULL` avant même la détection du conflit.
 * - PATCH : UPDATE ligne par ligne des seules colonnes du payload.
 * - ENSURE_THEN_PATCH : INSERT de la ligne par défaut sans écrasement, puis UPDATE (§7.2).
 *
 * `synced_at` n'est jamais envoyé (colonne serveur). Le LWW est appliqué par le trigger serveur.
 */
class SupabaseRemoteWriter(
    private val client: SupabaseClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : RemoteWriter {

    override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>): PushResult =
        classify(table) {
            val payloads = rows.map { parse(it.payload) }
            when (WriteOp.valueOf(op)) {
                WriteOp.UPSERT -> {
                    val (tombstones, full) = payloads.partition(::isTombstone)
                    full.groupBy { it.keys }.values.forEach { group ->
                        client.from(table).upsert(group) { onConflict = "id" }
                    }
                    tombstones.forEach { patch(table, it) }
                }
                WriteOp.PATCH -> payloads.forEach { patch(table, it) }
                WriteOp.ENSURE_THEN_PATCH -> payloads.forEach { ensureThenPatch(table, it) }
            }
        }

    override suspend fun sendOne(row: PendingWriteEntity): PushResult = sendBatch(
        row.tableName,
        row.op.name,
        listOf(row)
    )

    override suspend fun refreshSession(): Boolean = try {
        client.auth.refreshCurrentSession()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        AppLogger.warn("push_auth_refresh_failed type=${e::class.simpleName}")
        false
    }

    private suspend fun patch(table: String, payload: JsonObject) {
        val id = payload.getValue("id").jsonPrimitive.content
        client.from(table).update(JsonObject(payload - "id")) { filter { eq("id", id) } }
    }

    /** Étape 1 : ligne par défaut (`updated_at − 1 ms`, jamais écrasée) ; étape 2 : colonnes (§7.2). */
    private suspend fun ensureThenPatch(table: String, payload: JsonObject) {
        val updatedAt = payload.getValue("updated_at").jsonPrimitive.content
        val defaults = JsonObject(
            payload.filterKeys { it in ENSURE_KEYS } +
                ("updated_at" to JsonPrimitive(TimeMapping.millisToIso(TimeMapping.isoToMillis(updatedAt) - 1)))
        )
        client.from(table).upsert(defaults) {
            onConflict = "id"
            ignoreDuplicates = true
        }
        patch(table, JsonObject(payload.filterKeys { it !in ENSURE_KEYS - "id" }))
    }

    private fun parse(payload: String): JsonObject =
        JsonObject(json.decodeFromString(JsonObject.serializer(), payload) - SERVER_ONLY)

    private inline fun classify(table: String, block: () -> Unit): PushResult = try {
        block()
        PushResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        // Jamais le message : il contient l'URL et les en-têtes de la requête.
        val code = (e as? PostgrestRestException)?.code ?: "http_${e.statusCode}"
        val failure = PushResult.Failure(failureClassOf(e.statusCode), code)
        if (failure.failureClass == PushFailureClass.DEFINITIVE) AppLogger.warn("push_rejected table=$table pg=$code")
        failure
    } catch (e: IOException) {
        AppLogger.warn("push_transient table=$table type=${e::class.simpleName}")
        PushResult.Failure(PushFailureClass.TRANSIENT, "network")
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        // Payload illisible ou réponse inattendue : renvoyer ne changerait rien.
        AppLogger.warn("push_rejected table=$table pg=client type=${e::class.simpleName}")
        PushResult.Failure(PushFailureClass.DEFINITIVE, "client")
    }

    companion object {
        private val ENSURE_KEYS = setOf("id", "owner_id", "recipe_id")
        private val SERVER_ONLY = setOf("synced_at")

        /** Classe d'échec selon le statut HTTP (tableau §7.3). */
        fun failureClassOf(status: Int): PushFailureClass = when {
            status == HTTP_UNAUTHORIZED -> PushFailureClass.SESSION
            status == HTTP_TIMEOUT || status == HTTP_TOO_MANY || status >= HTTP_SERVER_ERROR ->
                PushFailureClass.TRANSIENT
            else -> PushFailureClass.DEFINITIVE
        }

        /** Tombstone : `deleted_at` posé (payload minimal `{id, updated_at, deleted_at}`). */
        fun isTombstone(payload: JsonObject): Boolean {
            val deleted = payload["deleted_at"] ?: return false
            return deleted !is JsonNull && deleted.jsonPrimitive.contentOrNull != null
        }

        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_TIMEOUT = 408
        private const val HTTP_TOO_MANY = 429
        private const val HTTP_SERVER_ERROR = 500
    }
}
