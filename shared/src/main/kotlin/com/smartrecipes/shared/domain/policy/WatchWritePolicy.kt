package com.smartrecipes.shared.domain.policy

/** Opération de synchronisation (design §7.2). */
enum class SyncOp { UPSERT, PATCH, ENSURE_THEN_PATCH }

/**
 * Écritures autorisées depuis la montre (design §3.3). Toute table, op ou colonne hors du tableau
 * lève [IllegalArgumentException] : c'est une erreur de programmation, fatale en debug.
 */
object WatchWritePolicy {

    private val USER_RECIPE_STATE_COLUMNS = setOf(
        "is_favorite",
        "last_cooked_at",
        "cooking_active",
        "cooking_step",
        "cooking_servings",
        "checked_ingredient_ids",
        "updated_at"
    )

    private val SHOPPING_ITEM_COLUMNS = setOf("is_checked", "updated_at")

    /** Vérifie l'autorisation ; lève [IllegalArgumentException] si l'écriture n'est pas permise. */
    fun require(table: String, op: SyncOp, columns: Set<String>) {
        val allowed = when (table) {
            "user_recipe_state" -> op == SyncOp.ENSURE_THEN_PATCH && columns.all { it in USER_RECIPE_STATE_COLUMNS }
            "cook_events" -> op == SyncOp.UPSERT // ligne neuve complète
            "shopping_items" -> op == SyncOp.PATCH && columns.all { it in SHOPPING_ITEM_COLUMNS }
            else -> false
        }
        require(allowed) {
            "Écriture montre interdite : table=$table op=$op colonnes=$columns"
        }
    }

    /** Variante non lançante, utile aux tests et aux gardes d'UI. */
    fun isAllowed(table: String, op: SyncOp, columns: Set<String>): Boolean =
        runCatching { require(table, op, columns) }.isSuccess
}
