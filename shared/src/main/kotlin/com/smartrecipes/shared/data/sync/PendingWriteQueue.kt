package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/**
 * Enfile une écriture dans `pending_writes` en appliquant la coalescence (design §7.2) :
 * une seule ligne par `(table_name, row_id)`.
 *
 * Règles de fusion d'une nouvelle écriture `n` sur une ligne existante `e` :
 * - `seq` est TOUJOURS conservé (ordre parent → enfant établi à la création) ;
 * - `updated_at` prend la valeur la plus récente ;
 * - l'op résultante : UPSERT l'emporte sur PATCH ; deux PATCH (ou deux ENSURE_THEN_PATCH)
 *   fusionnent leurs colonnes ; un PATCH suivant un UPSERT applique ses colonnes au payload UPSERT.
 *
 * La validité de l'op par rapport au registre [SyncTable] est vérifiée avant l'enfilement.
 */
class PendingWriteQueue(
    private val dao: PendingWriteDao,
    /** Compte connecté au moment de l'écriture (S28), noté sur la ligne en attente. */
    private val currentAccount: () -> String? = { null },
    private val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
) {

    /**
     * Insère ou fusionne une écriture. [payload] est un objet JSON : DTO complet pour UPSERT,
     * colonnes seules pour PATCH / ENSURE_THEN_PATCH.
     */
    suspend fun enqueue(table: String, rowId: String, op: WriteOp, payload: String, updatedAt: Long) {
        SyncTable.requireAllowed(table, op)

        val existing = dao.find(table, rowId)
        if (existing == null) {
            dao.insert(
                PendingWriteEntity(
                    tableName = table,
                    rowId = rowId,
                    op = op,
                    payload = payload,
                    updatedAt = updatedAt,
                    accountId = currentAccount()
                )
            )
            return
        }

        val (mergedOp, mergedPayload) = coalesce(existing, op, payload)
        val mergedUpdatedAt = maxOf(existing.updatedAt, updatedAt)
        dao.updateCoalesced(existing.seq, mergedOp.name, mergedPayload, mergedUpdatedAt)
    }

    private fun coalesce(existing: PendingWriteEntity, newOp: WriteOp, newPayload: String): Pair<WriteOp, String> =
        when {
            // UPSERT l'emporte toujours : la ligne complète est la plus récente.
            newOp == WriteOp.UPSERT -> WriteOp.UPSERT to newPayload
            // Nouvelle écriture PATCH/ENSURE sur un UPSERT existant : fusionner dans le payload UPSERT.
            existing.op == WriteOp.UPSERT -> WriteOp.UPSERT to mergeColumns(existing.payload, newPayload)
            // Deux PATCH (ou deux ENSURE_THEN_PATCH) : fusion des colonnes, dernière valeur gagnante.
            else -> newOp to mergeColumns(existing.payload, newPayload)
        }

    /** Fusionne deux objets JSON de colonnes ; les clés de [incoming] écrasent celles de [base]. */
    private fun mergeColumns(base: String, incoming: String): String {
        val baseObj = parseObject(base)
        val incomingObj = parseObject(incoming)
        val merged = buildJsonObject {
            baseObj.forEach { (k, v) -> put(k, v) }
            incomingObj.forEach { (k, v) -> put(k, v) }
        }
        return json.encodeToString(JsonObject.serializer(), merged)
    }

    private fun parseObject(raw: String): JsonObject =
        runCatching { json.decodeFromString(JsonObject.serializer(), raw) }
            .getOrElse { JsonObject(emptyMap()) }
}
