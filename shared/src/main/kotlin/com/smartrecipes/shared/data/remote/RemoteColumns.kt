package com.smartrecipes.shared.data.remote

/**
 * Colonnes explicites sélectionnées par le client pour chaque table (design §4.1). `search_document`
 * n'est JAMAIS sélectionné. `synced_at` est lu (curseur) mais jamais écrit. Ces listes servent aux
 * `select(Columns.list(...))` de PostgREST.
 */
object RemoteColumns {

    val RECIPE = listOf(
        "id", "owner_id", "visibility", "origin", "forked_from_id", "source_url",
        "source_url_normalized", "source_name", "title", "description", "notes", "servings",
        "prep_time", "cook_time", "total_time", "difficulty", "cuisine", "image_path",
        "thumb_path", "image_credit", "tags", "diet_flags", "language", "cooked_count",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val INGREDIENT = listOf(
        "id", "recipe_id", "owner_id", "position", "group_name", "quantity", "quantity_max",
        "unit", "name", "normalized_name", "note", "original_text",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val STEP = listOf(
        "id", "recipe_id", "owner_id", "position", "text", "timer_seconds",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val COLLECTION = listOf(
        "id", "owner_id", "name", "emoji", "color", "cover_image_path", "position",
        "smart_filter", "visibility", "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val COLLECTION_RECIPE = listOf(
        "id", "collection_id", "recipe_id", "owner_id", "position",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val SHOPPING_LIST = listOf(
        "id",
        "owner_id",
        "household_id",
        "name",
        "position",
        "created_at",
        "updated_at",
        "deleted_at",
        "synced_at"
    )

    val SHOPPING_ITEM = listOf(
        "id", "list_id", "owner_id", "name", "normalized_key", "quantity", "unit", "aisle",
        "is_checked", "in_pantry", "is_manual", "source_recipe_ids", "note", "position",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val USER_RECIPE_STATE = listOf(
        "id", "owner_id", "recipe_id", "is_favorite", "last_cooked_at", "personal_rating",
        "personal_notes", "cooking_active", "cooking_step", "cooking_servings",
        "checked_ingredient_ids", "pinned_at", "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val COOK_EVENT = listOf(
        "id", "owner_id", "recipe_id", "cooked_at", "device",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val PROFILE = listOf(
        "id",
        "pseudo",
        "avatar_url",
        "bio",
        "created_at",
        "updated_at",
        "deleted_at",
        "synced_at"
    )

    val USER_PREFERENCES = listOf(
        "id", "owner_id", "unit_system", "language", "default_servings", "diet_flags",
        "pantry_staples", "smart_collections_enabled", "fridge_items", "created_at", "updated_at",
        "deleted_at", "synced_at"
    )

    /** Familles et groupes (S28). */
    val HOUSEHOLD = listOf("id", "kind", "name", "created_by", "created_at", "updated_at", "deleted_at", "synced_at")

    val HOUSEHOLD_MEMBER = listOf(
        "id", "household_id", "user_id", "kind", "role", "joined_at", "created_at", "updated_at", "deleted_at",
        "synced_at"
    )

    /** Planning synchronisé (S28). */
    val MEAL_PLAN_ENTRY = listOf(
        "id", "owner_id", "household_id", "day", "recipe_id", "recipe_title", "servings", "position",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )

    val MEAL_PLAN_WEEK = listOf(
        "id", "owner_id", "household_id", "monday", "list_id", "contribution", "created_at", "updated_at",
        "deleted_at", "synced_at"
    )

    /** Colonnes à lire pour une table du registre `SyncTable`, ou null si la table n'est pas tirée. */
    fun forTable(table: String): List<String>? = when (table) {
        "recipes" -> RECIPE
        "ingredients" -> INGREDIENT
        "steps" -> STEP
        "collections" -> COLLECTION
        "collection_recipes" -> COLLECTION_RECIPE
        "shopping_lists" -> SHOPPING_LIST
        "shopping_items" -> SHOPPING_ITEM
        "user_recipe_state" -> USER_RECIPE_STATE
        "cook_events" -> COOK_EVENT
        "profiles" -> PROFILE
        "user_preferences" -> USER_PREFERENCES
        "households" -> HOUSEHOLD
        "household_members" -> HOUSEHOLD_MEMBER
        "meal_plan_entries" -> MEAL_PLAN_ENTRY
        "meal_plan_weeks" -> MEAL_PLAN_WEEK
        else -> null
    }

    val DEVICE_SESSION = listOf(
        "id", "owner_id", "device_id", "device_name", "platform", "last_seen_at", "revoked_at",
        "created_at", "updated_at", "deleted_at", "synced_at"
    )
}
