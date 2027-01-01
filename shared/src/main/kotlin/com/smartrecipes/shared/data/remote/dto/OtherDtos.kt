package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** DTO Supabase de `collections`. */
@Serializable
data class CollectionDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("name") val name: String,
    @SerialName("emoji") val emoji: String? = null,
    @SerialName("color") val color: String? = null,
    @SerialName("cover_image_path") val coverImagePath: String? = null,
    @SerialName("position") val position: Double = 0.0,
    @SerialName("smart_filter") val smartFilter: JsonElement? = null,
    @SerialName("visibility") val visibility: String = "PRIVATE",
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `collection_recipes`. */
@Serializable
data class CollectionRecipeDto(
    @SerialName("id") val id: String,
    @SerialName("collection_id") val collectionId: String,
    @SerialName("recipe_id") val recipeId: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("position") val position: Double = 0.0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `shopping_lists`. */
@Serializable
data class ShoppingListDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("name") val name: String,
    @SerialName("position") val position: Double = 0.0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null,
    @SerialName("household_id") val householdId: String? = null
)

/** DTO Supabase de `shopping_items`. */
@Serializable
data class ShoppingItemDto(
    @SerialName("id") val id: String,
    @SerialName("list_id") val listId: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("name") val name: String,
    @SerialName("normalized_key") val normalizedKey: String = "",
    @SerialName("quantity") val quantity: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("aisle") val aisle: String = "OTHER",
    @SerialName("is_checked") val isChecked: Boolean = false,
    @SerialName("in_pantry") val inPantry: Boolean = false,
    @SerialName("is_manual") val isManual: Boolean = false,
    @SerialName("source_recipe_ids") val sourceRecipeIds: List<String> = emptyList(),
    @SerialName("note") val note: String? = null,
    @SerialName("position") val position: Double = 0.0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `user_recipe_state`. */
@Serializable
data class UserRecipeStateDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("recipe_id") val recipeId: String,
    @SerialName("is_favorite") val isFavorite: Boolean = false,
    @SerialName("last_cooked_at") val lastCookedAt: String? = null,
    @SerialName("personal_rating") val personalRating: Int? = null,
    @SerialName("personal_notes") val personalNotes: String? = null,
    @SerialName("cooking_active") val cookingActive: Boolean = false,
    @SerialName("cooking_step") val cookingStep: Int? = null,
    @SerialName("cooking_servings") val cookingServings: Int? = null,
    @SerialName("checked_ingredient_ids") val checkedIngredientIds: List<String> = emptyList(),
    @SerialName("pinned_at") val pinnedAt: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `cook_events`. */
@Serializable
data class CookEventDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("recipe_id") val recipeId: String,
    @SerialName("cooked_at") val cookedAt: String,
    @SerialName("device") val device: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `profiles`. */
@Serializable
data class ProfileDto(
    @SerialName("id") val id: String,
    @SerialName("pseudo") val pseudo: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("bio") val bio: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `user_preferences`. */
@Serializable
data class UserPreferencesDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("unit_system") val unitSystem: String = "METRIC",
    @SerialName("language") val language: String = "fr",
    @SerialName("default_servings") val defaultServings: Int = 4,
    @SerialName("diet_flags") val dietFlags: List<String> = emptyList(),
    @SerialName("pantry_staples") val pantryStaples: List<String> = emptyList(),
    @SerialName("smart_collections_enabled") val smartCollectionsEnabled: Boolean = false,
    @SerialName("fridge_items") val fridgeItems: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `device_sessions`. */
@Serializable
data class DeviceSessionDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("device_name") val deviceName: String,
    @SerialName("platform") val platform: String = "WEAR_OS",
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)
