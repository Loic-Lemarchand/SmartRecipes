package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Requête envoyée à l'Edge Function parse-recipe (design §6.2). */
@Serializable
data class ParseRequestDto(
    // TEXT | URL | OCR
    @SerialName("kind") val kind: String,
    @SerialName("text") val text: String? = null,
    @SerialName("url") val url: String? = null,
    @SerialName("image") val image: ParseImageDto? = null,
    @SerialName("images") val images: List<ParseImageDto>? = null,
    // Étiquettes déjà employées par l'utilisateur : Gemini les reprend (filtres cohérents).
    @SerialName("known_tags") val knownTags: List<String>? = null,
    // Plusieurs recettes acceptées : la réponse porte alors `choices` au lieu de `recipe`.
    @SerialName("multi") val multi: Boolean = false,
    // Titre de la seule recette à extraire d'une source qui en contient plusieurs.
    @SerialName("only") val only: String? = null,
    @SerialName("locale") val locale: String = "fr",
    @SerialName("unit_system") val unitSystem: String = "METRIC"
)

@Serializable
data class ParseImageDto(
    @SerialName("mime") val mime: String = "image/jpeg",
    @SerialName("data_base64") val dataBase64: String
)

/** Réponse de succès de parse-recipe. */
@Serializable
data class ParseResponseDto(
    @SerialName("recipe") val recipe: ParsedRecipeDto? = null,
    @SerialName("choices") val choices: List<ParsedChoiceDto> = emptyList(),
    @SerialName("extraction") val extraction: String,
    @SerialName("quota") val quota: QuotaDto? = null,
    /** Trace des essais Gemini (modèle, résultat, durée), sans contenu : diagnostic seulement. */
    @SerialName("diagnostics") val diagnostics: String? = null
)

/** Une recette parmi plusieurs dans la source (`parse-recipe/several.ts`). */
@Serializable
data class ParsedChoiceDto(
    @SerialName("title") val title: String,
    @SerialName("url") val url: String? = null,
    @SerialName("start") val start: Int? = null,
    @SerialName("end") val end: Int? = null,
    @SerialName("images") val images: List<Int>? = null
)

@Serializable
data class QuotaDto(
    @SerialName("used") val used: Int,
    @SerialName("limit") val limit: Int
)

/** Recette brute renvoyée par parse-recipe (avant normalisation sur l'appareil). */
@Serializable
data class ParsedRecipeDto(
    @SerialName("title") val title: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("notes") val notes: String? = null,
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
    @SerialName("confidence") val confidence: Double = 0.0
)

@Serializable
data class ParsedIngredientDto(
    @SerialName("quantity") val quantity: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("name") val name: String,
    @SerialName("note") val note: String? = null,
    @SerialName("group") val group: String? = null
)

@Serializable
data class ParsedStepDto(
    @SerialName("order") val order: Int,
    @SerialName("text") val text: String,
    @SerialName("timer_seconds") val timerSeconds: Int? = null
)

/** Corps d'erreur normalisé de l'Edge Function (design §6.1). */
@Serializable
data class FunctionErrorDto(
    @SerialName("error") val error: String,
    @SerialName("retryable") val retryable: Boolean = false,
    @SerialName("retry_after_s") val retryAfterS: Int? = null,
    @SerialName("hint") val hint: String? = null
)

/** Article envoyé à `tidy-shopping-list`. */
@Serializable
data class TidyItemDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("quantity") val quantity: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("aisle") val aisle: String? = null,
    @SerialName("note") val note: String? = null
)

@Serializable
data class TidyRequestDto(
    @SerialName("items") val items: List<TidyItemDto>,
    @SerialName("locale") val locale: String = "fr"
)

/** Groupe renvoyé par `tidy-shopping-list` : articles remplacés et article rangé. */
@Serializable
data class TidyGroupDto(
    @SerialName("ids") val ids: List<String>,
    @SerialName("name") val name: String,
    @SerialName("quantity") val quantity: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("aisle") val aisle: String = "OTHER",
    @SerialName("note") val note: String? = null
)

@Serializable
data class TidyResponseDto(
    @SerialName("groups") val groups: List<TidyGroupDto>,
    @SerialName("diagnostics") val diagnostics: String? = null
)

/** Recette proposée au choix de `suggest` : repère court, jamais d'identifiant. */
@Serializable
data class SuggestCandidateDto(
    @SerialName("ref") val ref: String,
    @SerialName("title") val title: String,
    @SerialName("tags") val tags: List<String>,
    @SerialName("minutes") val minutes: Int? = null,
    @SerialName("favorite") val favorite: Boolean = false,
    @SerialName("rating") val rating: Int? = null,
    @SerialName("cooked_count") val cookedCount: Int = 0,
    @SerialName("days_since_cooked") val daysSinceCooked: Int? = null,
    @SerialName("community") val community: Boolean = false,
    @SerialName("owned") val owned: Boolean = false
)

/** Repas déjà prévu dans la semaine. */
@Serializable
data class PlannedDishDto(@SerialName("day") val day: String, @SerialName("title") val title: String)

/** Demande à `suggest` ; [kind] : « tonight », « week » ou « community ». */
@Serializable
data class SuggestRequestDto(
    @SerialName("kind") val kind: String,
    /** Jour de l'appareil, AAAA-MM-JJ. */
    @SerialName("date") val date: String,
    @SerialName("candidates") val candidates: List<SuggestCandidateDto>,
    /** Titres cuisinés ces derniers jours, pour varier. */
    @SerialName("recent") val recent: List<String>,
    @SerialName("days") val days: List<String> = emptyList(),
    @SerialName("planned") val planned: List<PlannedDishDto> = emptyList(),
    @SerialName("fridge") val fridge: List<String> = emptyList(),
    @SerialName("likes") val likes: List<String> = emptyList(),
    @SerialName("locale") val locale: String = "fr"
)

@Serializable
data class SuggestPickDto(
    @SerialName("ref") val ref: String,
    @SerialName("reason") val reason: String,
    @SerialName("slot") val slot: String? = null
)

@Serializable
data class SuggestResponseDto(
    @SerialName("picks") val picks: List<SuggestPickDto>,
    @SerialName("diagnostics") val diagnostics: String? = null
)
