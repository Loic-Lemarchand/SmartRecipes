package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** DTO Supabase de `households` (S28). */
@Serializable
data class HouseholdDto(
    @SerialName("id") val id: String,
    @SerialName("kind") val kind: String,
    @SerialName("name") val name: String,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
)

/** DTO Supabase de `household_members` (S28). */
@Serializable
data class HouseholdMemberDto(
    @SerialName("id") val id: String,
    @SerialName("household_id") val householdId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("kind") val kind: String,
    @SerialName("role") val role: String,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
)

/** DTO Supabase de `meal_plan_entries` (S28). */
@Serializable
data class MealPlanEntryDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("household_id") val householdId: String? = null,
    @SerialName("day") val day: String,
    @SerialName("recipe_id") val recipeId: String,
    @SerialName("recipe_title") val recipeTitle: String,
    @SerialName("servings") val servings: Int,
    @SerialName("position") val position: Double = 0.0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
)

/** DTO Supabase de `meal_plan_weeks` (S28). */
@Serializable
data class MealPlanWeekDto(
    @SerialName("id") val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("household_id") val householdId: String? = null,
    @SerialName("monday") val monday: String,
    @SerialName("list_id") val listId: String? = null,
    @SerialName("contribution") val contribution: JsonElement? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
)
