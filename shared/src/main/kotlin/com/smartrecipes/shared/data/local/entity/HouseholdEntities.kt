package com.smartrecipes.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Table `households` (S28, partage-foyer.md) : une famille (`FAMILY`, liste et planning communs) ou
 * un groupe (`GROUP`, recettes communes). Tirée seulement (écrite par les fonctions du serveur).
 */
@Entity(tableName = "households")
data class HouseholdEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `household_members` : un départ est un `deleted_at` (gardé pour que l'appareil l'apprenne). */
@Entity(
    tableName = "household_members",
    indices = [Index(value = ["household_id"]), Index(value = ["user_id"])]
)
data class HouseholdMemberEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "household_id") val householdId: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "joined_at") val joinedAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `meal_plan_entries` : un repas prévu (à soi, ou à la famille si [householdId]). */
@Entity(
    tableName = "meal_plan_entries",
    indices = [Index(value = ["day"])]
)
data class MealPlanEntryEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "household_id") val householdId: String?,
    @ColumnInfo(name = "day") val day: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    @ColumnInfo(name = "recipe_title") val recipeTitle: String,
    @ColumnInfo(name = "servings") val servings: Int,
    @ColumnInfo(name = "position") val position: Double,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)

/** Table `meal_plan_weeks` : ce que le planning d'une semaine a mis dans la liste (JSON). */
@Entity(tableName = "meal_plan_weeks")
data class MealPlanWeekEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "household_id") val householdId: String?,
    @ColumnInfo(name = "monday") val monday: String,
    @ColumnInfo(name = "list_id") val listId: String?,
    @ColumnInfo(name = "contribution") val contribution: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?
)
