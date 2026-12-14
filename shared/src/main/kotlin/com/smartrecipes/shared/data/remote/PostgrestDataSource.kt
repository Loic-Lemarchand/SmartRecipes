package com.smartrecipes.shared.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.json.JsonObject

/**
 * Source distante PostgREST (design §2.2, §7.3, §7.4). Expose des opérations typées sur des
 * colonnes EXPLICITES. Les détails de pagination/curseur du moteur de sync viendront dans une
 * feature ultérieure ; ici on fournit les primitives de lecture et d'écriture.
 */
class PostgrestDataSource(@PublishedApi internal val client: SupabaseClient) {

    /** Lit toutes les colonnes explicites de [table] appartenant à l'utilisateur courant. */
    suspend inline fun <reified T : Any> selectAll(table: String, columns: List<String>): List<T> =
        client.from(table).select(Columns.list(columns)).decodeList<T>()

    /** UPSERT d'une liste de lignes (clé de conflit sur `id`). */
    suspend inline fun <reified T : Any> upsert(table: String, rows: List<T>) {
        if (rows.isEmpty()) return
        client.from(table).upsert(rows)
    }

    /** PATCH des colonnes [values] sur la ligne [rowId]. */
    suspend fun patch(table: String, rowId: String, values: JsonObject) {
        client.from(table).update(values) { filter { eq("id", rowId) } }
    }
}
