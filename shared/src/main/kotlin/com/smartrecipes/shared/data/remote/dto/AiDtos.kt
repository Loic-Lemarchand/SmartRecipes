package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Recette envoyée à `recipe-ai` (lignes déjà mises en forme). */
@Serializable
data class RecipeAiRecipeDto(
    @SerialName("title") val title: String,
    @SerialName("ingredients") val ingredients: List<String>,
    @SerialName("steps") val steps: List<String>,
    @SerialName("servings") val servings: Int? = null,
    // « revise » : durées en minutes.
    @SerialName("prep_min") val prepMin: Int? = null,
    @SerialName("cook_min") val cookMin: Int? = null
)

/** Requête `recipe-ai` : `illustrate`, `ask`, `revise`, `enrich` ou `nutrition`. */
@Serializable
data class RecipeAiRequestDto(
    @SerialName("action") val action: String,
    @SerialName("recipe") val recipe: RecipeAiRecipeDto? = null,
    @SerialName("question") val question: String? = null,
    @SerialName("step_index") val stepIndex: Int? = null,
    // « ask » : échanges précédents de la conversation (4 au plus).
    @SerialName("history") val history: List<AskExchangeDto>? = null,
    // « ask » : types d'action que l'application sait afficher (en-tête du contrat, docs/contrat-ia.md).
    @SerialName("accepts") val accepts: List<String>? = null,
    @SerialName("known_tags") val knownTags: List<String>? = null,
    // « pantry » : photos du frigo (JPEG base64) ; « generate » : ingrédients disponibles et personnes.
    @SerialName("images") val images: List<String>? = null,
    @SerialName("ingredients") val ingredients: List<String>? = null,
    @SerialName("servings") val servings: Int? = null,
    @SerialName("locale") val locale: String = "fr"
)

/** Échange précédent avec l'assistant (« ask »). */
@Serializable
data class AskExchangeDto(
    @SerialName("question") val question: String,
    @SerialName("answer") val answer: String
)

/**
 * Geste proposé par l'assistant (« ask »), catalogue `_shared/actions.ts` : chaque type remplit
 * ses champs ; un type inconnu est ignoré.
 */
@Serializable
data class AskActionDto(
    @SerialName("type") val type: String,
    @SerialName("seconds") val seconds: Int? = null,
    @SerialName("label") val label: String? = null,
    @SerialName("ingredient") val ingredient: Int? = null,
    @SerialName("replacement") val replacement: String? = null,
    @SerialName("item") val item: String? = null,
    @SerialName("step") val step: Int? = null,
    @SerialName("servings") val servings: Int? = null,
    @SerialName("temperature_c") val temperatureC: Int? = null,
    @SerialName("preheat_seconds") val preheatSeconds: Int? = null,
    @SerialName("steps") val steps: List<AskStepDto>? = null
)

/** Étape n° [step] (1 = première) réécrite après un remplacement d'ingrédient. */
@Serializable
data class AskStepDto(
    @SerialName("step") val step: Int,
    @SerialName("text") val text: String
)

/** Proposition de l'atelier (« revise ») : un champ nul ne change pas. */
@Serializable
data class ProposalDto(
    @SerialName("title") val title: String? = null,
    @SerialName("servings") val servings: Int? = null,
    @SerialName("prep_min") val prepMin: Int? = null,
    @SerialName("cook_min") val cookMin: Int? = null,
    @SerialName("changes") val changes: List<LineChangeDto> = emptyList()
)

/** Ligne à changer : [target] « ingredient » ou « step », [op] « edit », « add » (après [n]) ou « remove ». */
@Serializable
data class LineChangeDto(
    @SerialName("target") val target: String,
    @SerialName("op") val op: String,
    @SerialName("n") val n: Int,
    @SerialName("text") val text: String = ""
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
    // « ask » : null si la fonction ne connaît pas encore les actions (ancienne version).
    @SerialName("actions") val actions: List<AskActionDto>? = null,
    // « revise » : changements proposés (nul : simple avis) et demandes suivantes suggérées.
    @SerialName("proposal") val proposal: ProposalDto? = null,
    @SerialName("suggestions") val suggestions: List<String> = emptyList(),
    @SerialName("enrichment") val enrichment: EnrichmentDto? = null,
    @SerialName("nutrition") val nutrition: NutritionDto? = null,
    @SerialName("items") val items: List<PantryItemDto>? = null,
    @SerialName("recipe") val recipe: ParsedRecipeDto? = null,
    @SerialName("queries") val queries: List<String>? = null,
    @SerialName("diagnostics") val diagnostics: String? = null
)
