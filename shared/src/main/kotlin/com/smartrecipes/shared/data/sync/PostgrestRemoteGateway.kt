package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.remote.RemoteColumns
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Lignes complètes de la dernière page tirée, en attendant que [MergeApplier] les applique
 * (le moteur ne manipule que des [RemoteRow] minimales).
 */
class PulledRowCache {
    private val rows = ConcurrentHashMap<String, JsonObject>()

    fun put(table: String, id: String, row: JsonObject) {
        rows["$table/$id"] = row
    }

    /** Retire et renvoie la ligne (chaque ligne n'est appliquée qu'une fois). */
    fun take(table: String, id: String): JsonObject? = rows.remove("$table/$id")

    fun clear() = rows.clear()
}

/** Lecture des champs de curseur et de fusion d'une ligne PostgREST. */
object RemoteRowParser {
    fun parse(row: JsonObject): RemoteRow = RemoteRow(
        id = row.getValue("id").jsonPrimitive.content,
        syncedAtMillis = TimeMapping.isoToMillis(row.getValue("synced_at").jsonPrimitive.content),
        updatedAtMillis = TimeMapping.isoToMillis(row.getValue("updated_at").jsonPrimitive.content),
        deleted = row["deleted_at"].let { it != null && it !is JsonNull }
    )

    /** `synced_at` exact (microsecondes) de la ligne, au format accepté par un filtre PostgREST. */
    fun exactSyncedAt(row: JsonObject): String =
        TimeMapping.isoToInstant(row.getValue("synced_at").jsonPrimitive.content).toString()
}

/**
 * Passerelle de pull PostgREST (design §7.4) :
 * `synced_at > from OR (synced_at = from AND id > fromId)`, tri `(synced_at, id)`, page de [limit].
 * La RLS ne renvoie que les lignes de l'utilisateur connecté.
 *
 * Le curseur est stocké en millisecondes alors que `synced_at` est en microsecondes : entre deux
 * pages d'un même passage, la valeur exacte de la dernière ligne est réutilisée pour que l'égalité
 * du départage par `id` fonctionne. D'un passage à l'autre, la fenêtre de recouvrement de 2 min
 * du moteur couvre la troncature (ré-application idempotente).
 */
class PostgrestRemoteGateway(
    private val client: SupabaseClient,
    private val cache: PulledRowCache
) : RemoteGateway {

    private data class ExactCursor(val millis: Long, val id: String, val iso: String)

    private val lastCursor = ConcurrentHashMap<String, ExactCursor>()

    override suspend fun pullPage(
        table: String,
        fromSyncedAtMillis: Long,
        fromId: String,
        limit: Int
    ): List<RemoteRow> {
        val columns = RemoteColumns.forTable(table) ?: return emptyList()
        val from = lastCursor[table]
            ?.takeIf { it.millis == fromSyncedAtMillis && it.id == fromId }
            ?.iso
            ?: Instant.ofEpochMilli(fromSyncedAtMillis).toString()

        val rows = client.from(table).select(Columns.list(columns)) {
            filter {
                or {
                    gt("synced_at", from)
                    and {
                        eq("synced_at", from)
                        gt("id", fromId)
                    }
                }
            }
            order("synced_at", Order.ASCENDING)
            order("id", Order.ASCENDING)
            limit(limit.toLong())
        }.decodeList<JsonObject>()

        val parsed = rows.map { row ->
            RemoteRowParser.parse(row).also { cache.put(table, it.id, row) }
        }
        rows.lastOrNull()?.let { last ->
            val r = parsed.last()
            lastCursor[table] = ExactCursor(r.syncedAtMillis, r.id, RemoteRowParser.exactSyncedAt(last))
        }
        return parsed
    }
}
