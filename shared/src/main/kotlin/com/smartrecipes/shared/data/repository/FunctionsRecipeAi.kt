package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.RecipeAiRecipeDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiRequestDto
import com.smartrecipes.shared.domain.ai.GeneratedImage
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.ai.PantryFinding
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.RecipeEnrichment
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import java.util.Base64
import kotlin.math.roundToInt

/** Fonctions IA lourdes par l'Edge Function `recipe-ai` (mode IA avancée). */
class FunctionsRecipeAi(
    private val functions: FunctionsDataSource,
    private val locale: () -> String = { "fr" }
) : RecipeAi {

    override suspend fun illustrate(recipe: Recipe): GeneratedImage {
        val response = call("illustrate", recipe)
        response.svg?.let { return GeneratedImage(bytes = null, mime = null, svg = it) }
        val image = response.image ?: throw ImportException(ImportError.AiInvalidResponse)
        val bytes = runCatching { Base64.getDecoder().decode(image.dataBase64) }.getOrNull()
            ?: throw ImportException(ImportError.AiInvalidResponse)
        return GeneratedImage(bytes, image.mime)
    }

    override suspend fun ask(recipe: Recipe, question: String, stepIndex: Int?): String =
        call("ask", recipe, question = question.trim(), stepIndex = stepIndex).answer
            ?: throw ImportException(ImportError.AiInvalidResponse)

    override suspend fun enrich(recipe: Recipe, knownTags: List<String>): RecipeEnrichment {
        val dto = call("enrich", recipe, knownTags = knownTags).enrichment
            ?: throw ImportException(ImportError.AiInvalidResponse)
        return RecipeEnrichment(
            tags = dto.tags,
            dietFlags = dto.dietFlags.mapNotNull { runCatching { DietFlag.valueOf(it) }.getOrNull() }.toSet(),
            cuisine = dto.cuisine,
            difficulty = dto.difficulty?.let { runCatching { Difficulty.valueOf(it) }.getOrNull() }
        )
    }

    override suspend fun nutrition(recipe: Recipe): NutritionEstimate {
        val dto = call("nutrition", recipe).nutrition ?: throw ImportException(ImportError.AiInvalidResponse)
        return NutritionEstimate(
            servings = dto.servings,
            kcal = dto.kcal.roundToInt(),
            proteinG = dto.proteinG.roundToInt(),
            carbsG = dto.carbsG.roundToInt(),
            fatG = dto.fatG.roundToInt(),
            fiberG = dto.fiberG.roundToInt(),
            confidence = dto.confidence,
            note = dto.note
        )
    }

    override suspend fun imageKeywords(recipe: Recipe): List<String> =
        call("keywords", recipe).queries?.takeIf { it.isNotEmpty() }
            ?: throw ImportException(ImportError.AiInvalidResponse)

    override suspend fun scanPantry(jpegs: List<ByteArray>): List<PantryFinding> {
        if (jpegs.isEmpty()) return emptyList()
        val encoder = Base64.getEncoder()
        val response = functions.recipeAi(
            RecipeAiRequestDto(action = "pantry", images = jpegs.map(encoder::encodeToString), locale = locale())
        )
        val items = response.items ?: throw ImportException(ImportError.AiInvalidResponse)
        return items.map { PantryFinding(it.name, it.sure) }
    }

    private suspend fun call(
        action: String,
        recipe: Recipe,
        question: String? = null,
        stepIndex: Int? = null,
        knownTags: List<String> = emptyList()
    ) = functions.recipeAi(
        RecipeAiRequestDto(
            action = action,
            recipe = toDto(recipe),
            question = question,
            stepIndex = stepIndex,
            knownTags = knownTags.takeIf { it.isNotEmpty() },
            locale = locale()
        )
    )

    companion object {
        private const val MAX_TITLE = 200
        private const val MAX_LINE = 300
        private const val MAX_STEP = 2000
        private const val MAX_INGREDIENTS = 150
        private const val MAX_STEPS = 100

        /** Recette → lignes envoyées à l'IA, aux limites du serveur. */
        fun toDto(recipe: Recipe) = RecipeAiRecipeDto(
            title = recipe.title.ifBlank { "Recette" }.take(MAX_TITLE),
            ingredients = recipe.ingredients.sortedBy { it.position }.take(MAX_INGREDIENTS)
                .map { IngredientText.line(it).take(MAX_LINE) },
            steps = recipe.steps.sortedBy { it.position }.take(MAX_STEPS).map { it.text.take(MAX_STEP) },
            servings = recipe.servings?.takeIf { it in 1..100 }
        )
    }
}
