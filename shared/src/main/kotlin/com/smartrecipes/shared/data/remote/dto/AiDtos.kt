package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Recette envoyée à `recipe-ai` (lignes déjà mises en forme). */
@Serializable
data class RecipeAiRecipeDto(
    @SerialName("title") val title: String,
    @SerialName("ingredients") val ingredients: List<String>,
    @SerialName("steps") val steps: List<String>,
    @SerialName("servings") val servings: Int? = null
)

/** Requête `recipe-ai` : `illustrate`, `ask`, `enrich` ou `nutrition`. */
@Serializable
data class RecipeAiRequestDto(
    @SerialName("action") val action: String,
    @SerialName("recipe") val recipe: RecipeAiRecipeDto? = null,
    @SerialName("question") val question: String? = null,
    @SerialName("step_index") val stepIndex: Int? = null,
    @SerialName("known_tags") val knownTags: List<String>? = null,
    // « pantry » : photos du frigo (JPEG base64) ; « generate » : ingrédients disponibles et personnes.
    @SerialName("images") val images: List<String>? = null,
    @SerialName("ingredients") val ingredients: List<String>? = null,
    @SerialName("servings") val servings: Int? = null,
    @SerialName("locale") val locale: String = "fr"
)

/** Aliment vu sur une photo du frigo ; [sure] faux s'il est mal visible. */
@Serializable
data class PantryItemDto(
    @SerialName("name") val name: String,
    @SerialName("sure") val sure: Boolean = true
)

@Serializable
data class EnrichmentDto(
    @SerialName("tags") val tags: List<String> = emptyList(),
    @SerialName("diet_flags") val dietFlags: List<String> = emptyList(),
    @SerialName("cuisine") val cuisine: String? = null,
    @SerialName("difficulty") val difficulty: String? = null
)

@Serializable
data class NutritionDto(
    @SerialName("servings") val servings: Int = 1,
    @SerialName("kcal") val kcal: Double,
    @SerialName("protein_g") val proteinG: Double = 0.0,
    @SerialName("carbs_g") val carbsG: Double = 0.0,
    @SerialName("fat_g") val fatG: Double = 0.0,
    @SerialName("fiber_g") val fiberG: Double = 0.0,
    @SerialName("confidence") val confidence: Double = 0.5,
    @SerialName("note") val note: String? = null
)

/** Réponse `recipe-ai` : un seul des champs de résultat est rempli, selon l'action. */
@Serializable
data class RecipeAiResponseDto(
    @SerialName("action") val action: String,
    @SerialName("image") val image: ParseImageDto? = null,
    // Illustration de repli : dessin SVG du modèle texte (quand aucun modèle d'image n'est utilisable).
    @SerialName("svg") val svg: String? = null,
    @SerialName("answer") val answer: String? = null,
    @SerialName("enrichment") val enrichment: EnrichmentDto? = null,
    @SerialName("nutrition") val nutrition: NutritionDto? = null,
    @SerialName("items") val items: List<PantryItemDto>? = null,
    @SerialName("recipe") val recipe: ParsedRecipeDto? = null,
    @SerialName("queries") val queries: List<String>? = null,
    @SerialName("diagnostics") val diagnostics: String? = null
)
