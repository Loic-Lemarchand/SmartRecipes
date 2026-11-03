package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Requête envoyée à l'Edge Function parse-recipe (design §6.2). */
@Serializable
data class ParseRequestDto(
    @SerialName("kind") val kind: String, // TEXT | URL | OCR
    @SerialName("text") val text: String? = null,
    @SerialName("url") val url: String? = null,
    @SerialName("image") val image: ParseImageDto? = null,
    @SerialName("locale") val locale: String = "fr",
    @SerialName("unit_system") val unitSystem: String = "METRIC",
)

@Serializable
data class ParseImageDto(
    @SerialName("mime") val mime: String = "image/jpeg",
    @SerialName("data_base64") val dataBase64: String,
)

/** Réponse de succès de parse-recipe. */
@Serializable
data class ParseResponseDto(
    @SerialName("recipe") val recipe: ParsedRecipeDto,
    @SerialName("extraction") val extraction: String,
    @SerialName("quota") val quota: QuotaDto? = null,
)

@Serializable
data class QuotaDto(
    @SerialName("used") val used: Int,
    @SerialName("limit") val limit: Int,
)

/** Recette brute renvoyée par parse-recipe (avant normalisation sur l'appareil). */
@Serializable
data class ParsedRecipeDto(
    @SerialName("title") val title: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("servings") val servings: Int? = null,
    @SerialName("prep_time") val prepTime: Int? = null,
    @SerialName("cook_time") val cookTime: Int? = null,
    @SerialName("total_time") val totalTime: Int? = null,
    @SerialName("difficulty") val difficulty: String? = null,
    @SerialName("ingredients") val ingredients: List<ParsedIngredientDto> = emptyList(),
    @SerialName("steps") val steps: List<ParsedStepDto> = emptyList(),
    @SerialName("tags") val tags: List<String> = emptyList(),
    @SerialName("cuisine") val cuisine: String? = null,
    @SerialName("diet_flags") val dietFlags: List<String> = emptyList(),
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("source_name") val sourceName: String? = null,
    @SerialName("language") val language: String? = null,
    @SerialName("confidence") val confidence: Double = 0.0,
)

@Serializable
data class ParsedIngredientDto(
    @SerialName("quantity") val quantity: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("name") val name: String,
    @SerialName("note") val note: String? = null,
    @SerialName("group") val group: String? = null,
)

@Serializable
data class ParsedStepDto(
    @SerialName("order") val order: Int,
    @SerialName("text") val text: String,
    @SerialName("timer_seconds") val timerSeconds: Int? = null,
)

/** Corps d'erreur normalisé de l'Edge Function (design §6.1). */
@Serializable
data class FunctionErrorDto(
    @SerialName("error") val error: String,
    @SerialName("retryable") val retryable: Boolean = false,
    @SerialName("retry_after_s") val retryAfterS: Int? = null,
    @SerialName("hint") val hint: String? = null,
)
