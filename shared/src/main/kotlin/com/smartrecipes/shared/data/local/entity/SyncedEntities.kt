package com.smartrecipes.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Table `collections` (design §7.1). */
@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "emoji") val emoji: String?,
    @ColumnInfo(name = "color") val color: String?,
    @ColumnInfo(name = "cover_recipe_id") val coverRecipeId: String?,
    @ColumnInfo(name = "position") val position: Double,
    @ColumnInfo(name = "smart_filter") val smartFilter: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table d'association `collection_recipes` (design §7.1). Unique `(collection_id, recipe_id)`. */
@Entity(
    tableName = "collection_recipes",
    indices = [Index(value = ["collection_id", "recipe_id"], unique = true)]
)
data class CollectionRecipeEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "collection_id") val collectionId: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "position") val position: Double,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `shopping_lists` (design §7.1). */
@Entity(tableName = "shopping_lists")
data class ShoppingListEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    /** Famille qui partage la liste (S28), sinon null. */
    @ColumnInfo(name = "household_id") val householdId: String? = null
)

/** Table `shopping_items` (design §7.1). Index sur `(list_id)`. */
@Entity(
    tableName = "shopping_items",
    indices = [Index(value = ["list_id"])]
)
data class ShoppingItemEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "list_id") val listId: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "quantity") val quantity: Double?,
    @ColumnInfo(name = "unit") val unit: String?,
    @ColumnInfo(name = "aisle") val aisle: String,
    @ColumnInfo(name = "is_checked") val isChecked: Boolean,
    @ColumnInfo(name = "is_manual") val isManual: Boolean,
    @ColumnInfo(name = "in_pantry") val inPantry: Boolean,
    @ColumnInfo(name = "note") val note: String?,
    @ColumnInfo(name = "source_recipe_ids") val sourceRecipeIds: List<String>,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `user_recipe_state` (design §7.1). Unique `(recipe_id)`. */
@Entity(
    tableName = "user_recipe_state",
    indices = [Index(value = ["recipe_id"], unique = true)]
)
data class UserRecipeStateEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "personal_rating") val personalRating: Int?,
    @ColumnInfo(name = "personal_notes") val personalNotes: String?,
    @ColumnInfo(name = "last_cooked_at") val lastCookedAt: Long?,
    @ColumnInfo(name = "cooking_active") val cookingActive: Boolean,
    @ColumnInfo(name = "cooking_step") val cookingStep: Int?,
    @ColumnInfo(name = "cooking_servings") val cookingServings: Int?,
    @ColumnInfo(name = "checked_ingredient_ids") val checkedIngredientIds: List<String>,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    @ColumnInfo(name = "pinned_at") val pinnedAt: Long? = null
)

/** Table `cook_events` (design §7.1). Insertion seule. Index `(recipe_id, cooked_at)`. */
@Entity(
    tableName = "cook_events",
    indices = [Index(value = ["recipe_id", "cooked_at"])]
)
data class CookEventEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    @ColumnInfo(name = "device") val device: String,
    @ColumnInfo(name = "cooked_at") val cookedAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `profiles` (une ligne, design §7.1). */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "username") val username: String,
    @ColumnInfo(name = "avatar_url") val avatarUrl: String?,
    @ColumnInfo(name = "bio") val bio: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `user_preferences` (une ligne, design §7.1). */
@Entity(tableName = "user_preferences")
data class UserPreferencesEntity(
    @PrimaryKey @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "unit_system") val unitSystem: String,
    @ColumnInfo(name = "language") val language: String?,
    @ColumnInfo(name = "default_servings") val defaultServings: Int,
    @ColumnInfo(name = "diet_flags") val dietFlags: List<String>,
    @ColumnInfo(name = "pantry_staples") val pantryStaples: List<String>,
    @ColumnInfo(name = "smart_collections_enabled") val smartCollectionsEnabled: Boolean,
    @ColumnInfo(name = "clipboard_import_enabled") val clipboardImportEnabled: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    /** « Mon frigo » : ce que l'utilisateur a sous la main, dans l'ordre de saisie (version 2). */
    @ColumnInfo(name = "fridge_items", defaultValue = "'[]'") val fridgeItems: List<String> = emptyList()
)

/** Table `device_sessions` (design §7.1). */
@Entity(tableName = "device_sessions")
data class DeviceSessionEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "device_name") val deviceName: String?,
    @ColumnInfo(name = "device") val device: String,
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: Long?,
    @ColumnInfo(name = "revoked_at") val revokedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)
