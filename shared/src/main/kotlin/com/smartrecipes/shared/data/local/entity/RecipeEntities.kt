package com.smartrecipes.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Entité Room de la table `recipes` (design §7.1). Les identifiants et énumérations sont stockés
 * en texte, les horodatages en millisecondes epoch, les tableaux en JSON (voir
 * [com.smartrecipes.shared.data.local.Converters]). AUCUN `@ForeignKey` : l'intégrité est garantie
 * par le serveur et le pull, les relations sont de simples index (§7.1).
 */
@Entity(
    tableName = "recipes",
    indices = [
        Index(value = ["deleted_at", "updated_at"]),
        Index(value = ["source_url_normalized"]),
        Index(value = ["title"])
    ]
)
data class RecipeEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "visibility") val visibility: String,
    @ColumnInfo(name = "origin") val origin: String,
    @ColumnInfo(name = "forked_from_id") val forkedFromId: String?,
    @ColumnInfo(name = "source_url") val sourceUrl: String?,
    @ColumnInfo(name = "source_url_normalized") val sourceUrlNormalized: String?,
    @ColumnInfo(name = "source_name") val sourceName: String?,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "description") val description: String?,
    @ColumnInfo(name = "servings") val servings: Int?,
    @ColumnInfo(name = "prep_time") val prepTimeMin: Int?,
    @ColumnInfo(name = "cook_time") val cookTimeMin: Int?,
    @ColumnInfo(name = "total_time") val totalTimeMin: Int?,
    @ColumnInfo(name = "difficulty") val difficulty: String?,
    @ColumnInfo(name = "cuisine") val cuisine: String?,
    @ColumnInfo(name = "image_path") val imagePath: String?,
    @ColumnInfo(name = "thumb_path") val thumbPath: String?,
    @ColumnInfo(name = "tags") val tags: List<String>,
    @ColumnInfo(name = "diet_flags") val dietFlags: List<String>,
    @ColumnInfo(name = "language") val language: String?,
    @ColumnInfo(name = "cooked_count") val cookedCount: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    @ColumnInfo(name = "image_credit") val imageCredit: String? = null,
    @ColumnInfo(name = "notes") val notes: String? = null
)

/** Entité Room de la table `ingredients` (design §7.1). Pas de `@ForeignKey` ; index sur le parent. */
@Entity(
    tableName = "ingredients",
    indices = [
        Index(value = ["recipe_id", "position"]),
        Index(value = ["normalized_name"])
    ]
)
data class IngredientEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "ingredient_group") val group: String?,
    @ColumnInfo(name = "quantity") val quantity: Double?,
    @ColumnInfo(name = "quantity_max") val quantityMax: Double?,
    @ColumnInfo(name = "unit") val unit: String?,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String?,
    @ColumnInfo(name = "note") val note: String?,
    @ColumnInfo(name = "original_text") val originalText: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Entité Room de la table `steps` (design §7.1). Pas de `@ForeignKey` ; index sur le parent. */
@Entity(
    tableName = "steps",
    indices = [Index(value = ["recipe_id", "position"])]
)
data class StepEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "text") val text: String,
    @ColumnInfo(name = "timer_seconds") val timerSeconds: Int?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)
