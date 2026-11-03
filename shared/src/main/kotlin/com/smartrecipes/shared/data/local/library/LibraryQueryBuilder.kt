package com.smartrecipes.shared.data.local.library

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/** Critère de tri de la bibliothèque (design §11.1, EX-23). */
enum class LibrarySort { RECENT, ALPHABETICAL, MOST_COOKED, TOTAL_TIME }

/** État « réalisée » pour le filtre (EX-22). */
enum class CookedFilter { ANY, COOKED, NOT_COOKED }

/**
 * Filtre de bibliothèque (design §11.1, EX-22). Tous les champs sont optionnels ; une valeur nulle
 * ou vide signifie « pas de contrainte ». Les `tags` et `dietFlags` sont des correspondances ET
 * (toutes les étiquettes demandées doivent être présentes).
 */
data class LibraryFilter(
    val collectionId: String? = null,
    val tags: List<String> = emptyList(),
    val dietFlags: List<String> = emptyList(),
    val difficulty: String? = null,
    val maxTotalTimeMin: Int? = null,
    val favoritesOnly: Boolean = false,
    val cooked: CookedFilter = CookedFilter.ANY,
    val sort: LibrarySort = LibrarySort.RECENT,
)

/**
 * Construit une requête SQL dynamique et paramétrée pour la bibliothèque (design §11.1). Toutes
 * les valeurs variables passent par des liaisons `?` (jamais de concaténation de valeurs) pour
 * éviter toute injection. Les lignes supprimées sont toujours exclues (`deleted_at IS NULL`).
 */
object LibraryQueryBuilder {

    fun build(filter: LibraryFilter, ownerId: String): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = StringBuilder("SELECT r.* FROM recipes r")

        // Jointure d'état personnel uniquement si nécessaire (favoris / réalisée).
        val needsState = filter.favoritesOnly || filter.cooked != CookedFilter.ANY
        if (needsState) {
            sql.append(
                " LEFT JOIN user_recipe_state s " +
                    "ON s.recipe_id = r.id AND s.deleted_at IS NULL",
            )
        }
        if (filter.collectionId != null) {
            sql.append(
                " JOIN collection_recipes cr " +
                    "ON cr.recipe_id = r.id AND cr.deleted_at IS NULL AND cr.collection_id = ?",
            )
            args.add(filter.collectionId)
        }

        sql.append(" WHERE r.deleted_at IS NULL AND r.owner_id = ?")
        args.add(ownerId)

        if (filter.difficulty != null) {
            sql.append(" AND r.difficulty = ?")
            args.add(filter.difficulty)
        }
        if (filter.maxTotalTimeMin != null) {
            sql.append(" AND r.total_time IS NOT NULL AND r.total_time <= ?")
            args.add(filter.maxTotalTimeMin)
        }
        if (filter.favoritesOnly) {
            sql.append(" AND s.is_favorite = 1")
        }
        when (filter.cooked) {
            CookedFilter.COOKED -> sql.append(" AND s.last_cooked_at IS NOT NULL")
            CookedFilter.NOT_COOKED -> sql.append(" AND (s.last_cooked_at IS NULL)")
            CookedFilter.ANY -> Unit
        }
        // Les tableaux sont stockés en JSON : correspondance par sous-chaîne entre guillemets.
        for (tag in filter.tags) {
            sql.append(" AND r.tags LIKE ?")
            args.add("%\"$tag\"%")
        }
        for (flag in filter.dietFlags) {
            sql.append(" AND r.diet_flags LIKE ?")
            args.add("%\"$flag\"%")
        }

        sql.append(" ORDER BY ")
        sql.append(
            when (filter.sort) {
                LibrarySort.RECENT -> "r.updated_at DESC"
                LibrarySort.ALPHABETICAL -> "r.title COLLATE NOCASE ASC"
                LibrarySort.MOST_COOKED -> "r.cooked_count DESC, r.updated_at DESC"
                LibrarySort.TOTAL_TIME -> "r.total_time IS NULL, r.total_time ASC"
            },
        )

        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }
}
