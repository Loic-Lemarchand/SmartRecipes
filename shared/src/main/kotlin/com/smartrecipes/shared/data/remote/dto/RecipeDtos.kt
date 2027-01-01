package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DTO Supabase de `recipes` (design §2.5, §4.1). Colonnes EXPLICITES : `search_document` et
 * `synced_at` ne sont jamais sélectionnés par le client. `synced_at` est néanmoins exposé en
 * lecture seule pour le curseur de synchronisation (rempli par le serveur, jamais écrit).
 */
@Serializable
data class RecipeDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("visibility") val visibility: String,
    @SerialName("origin") val origin: String,
    @SerialName("forked_from_id") val forkedFromId: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("source_url_normalized") val sourceUrlNormalized: String? = null,
    @SerialName("source_name") val sourceName: String? = null,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String? = null,
    @SerialName("notes") val notes: String? = null,
    @SerialName("servings") val servings: Int? = null,
    @SerialName("prep_time") val prepTime: Int? = null,
    @SerialName("cook_time") val cookTime: Int? = null,
    @SerialName("total_time") val totalTime: Int? = null,
    @SerialName("difficulty") val difficulty: String? = null,
    @SerialName("cuisine") val cuisine: String? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("thumb_path") val thumbPath: String? = null,
    @SerialName("image_credit") val imageCredit: String? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
    @SerialName("diet_flags") val dietFlags: List<String> = emptyList(),
    @SerialName("language") val language: String? = null,
    @SerialName("cooked_count") val cookedCount: Int = 0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/**
 * DTO Supabase de `ingredients`. La colonne SQL `group_name` est mappée vers `group` dans le
 * domaine ; le DTO conserve `group_name` (nom réel de colonne).
 */
@Serializable
data class IngredientDto(
    @SerialName("id") val id: String,
    @SerialName("recipe_id") val recipeId: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("position") val position: Int,
    @SerialName("group_name") val groupName: String? = null,
    @SerialName("quantity") val quantity: Double? = null,
    @SerialName("quantity_max") val quantityMax: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("name") val name: String,
    @SerialName("normalized_name") val normalizedName: String = "",
    @SerialName("note") val note: String? = null,
    @SerialName("original_text") val originalText: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)

/** DTO Supabase de `steps`. */
@Serializable
data class StepDto(
    @SerialName("id") val id: String,
    @SerialName("recipe_id") val recipeId: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("position") val position: Int,
    @SerialName("text") val text: String,
    @SerialName("timer_seconds") val timerSeconds: Int? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("synced_at") val syncedAt: String? = null
)
