package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.AskActionDto
import com.smartrecipes.shared.data.remote.dto.AskExchangeDto
import com.smartrecipes.shared.data.remote.dto.ProposalDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiRecipeDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiRequestDto
import com.smartrecipes.shared.domain.ai.AssistantAction
import com.smartrecipes.shared.domain.ai.AssistantExchange
import com.smartrecipes.shared.domain.ai.AssistantReply
import com.smartrecipes.shared.domain.ai.GeneratedImage
import com.smartrecipes.shared.domain.ai.LineChange
import com.smartrecipes.shared.domain.ai.LineOp
import com.smartrecipes.shared.domain.ai.LineTarget
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.ai.PantryFinding
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.RecipeEnrichment
import com.smartrecipes.shared.domain.ai.RecipeRevision
import com.smartrecipes.shared.domain.ai.RevisionProposal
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

    override suspend fun ask(
        recipe: Recipe,
        question: String,
        stepIndex: Int?,
        history: List<AssistantExchange>
    ): AssistantReply {
        val response = functions.recipeAi(
            RecipeAiRequestDto(
                action = "ask",
                recipe = toDto(recipe),
                question = question.trim(),
                stepIndex = stepIndex,
                history = historyDto(history),
                accepts = AssistantAction.ACCEPTED,
                locale = locale()
            )
        )
        val answer = response.answer ?: throw ImportException(ImportError.AiInvalidResponse)
        return AssistantReply.of(answer, response.actions?.let(::toActions))
    }

    override suspend fun revise(
        recipe: Recipe,
        message: String,
        history: List<AssistantExchange>
    ): RecipeRevision {
        val response = functions.recipeAi(
            RecipeAiRequestDto(
                action = "revise",
                recipe = toDto(recipe).copy(
                    prepMin = recipe.prepTimeMin?.takeIf { it in 0..MAX_MINUTES },
                    cookMin = recipe.cookTimeMin?.takeIf { it in 0..MAX_MINUTES }
                ),
                question = message.trim(),
                history = historyDto(history),
                locale = locale()
            )
        )
        val answer = response.answer ?: throw ImportException(ImportError.AiInvalidResponse)
        return RecipeRevision(
            answer = answer,
            // Changement inconnu (version future du serveur) : proposition refusée, jamais appliquée à moitié.
            proposal = response.proposal?.let {
                toProposal(it) ?: throw ImportException(ImportError.AiInvalidResponse)
            },
            suggestions = response.suggestions
        )
    }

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
        private const val MAX_MINUTES = 10_080

        private const val MAX_HISTORY = 4
        private const val DEFAULT_PREHEAT = 600
        private const val MAX_QUESTION = 500
        private const val MAX_ANSWER = 800

        /** Derniers échanges non vides, aux limites du serveur ; null si aucun. */
        fun historyDto(history: List<AssistantExchange>): List<AskExchangeDto>? =
            history.filter { it.question.isNotBlank() && it.answer.isNotBlank() }
                .takeLast(MAX_HISTORY)
                .map { AskExchangeDto(it.question.trim().take(MAX_QUESTION), it.answer.trim().take(MAX_ANSWER)) }
                .takeIf { it.isNotEmpty() }

        /** Gestes connus de l'application ; un type inconnu (version future du serveur) est ignoré. */
        fun toActions(dtos: List<AskActionDto>): List<AssistantAction> = dtos.mapNotNull(::toAction)

        private fun toAction(dto: AskActionDto): AssistantAction? = when (dto.type) {
            "timer" -> dto.seconds?.let { AssistantAction.Timer(it, dto.label?.trim().orEmpty()) }
            "substitute" -> {
                val index = dto.ingredient?.minus(1)?.takeIf { it >= 0 }
                val line = dto.replacement?.trim()?.takeIf { it.isNotEmpty() }
                if (index != null && line != null) AssistantAction.Substitute(index, line, rewritten(dto)) else null
            }
            "shopping" -> dto.item?.trim()?.takeIf { it.isNotEmpty() }?.let { AssistantAction.Shopping(it) }
            "step" -> dto.step?.minus(1)?.takeIf { it >= 0 }?.let { AssistantAction.Step(it) }
            "servings" -> dto.servings?.takeIf { it > 0 }?.let { AssistantAction.Servings(it) }
            "oven" -> dto.temperatureC?.takeIf { it > 0 }?.let {
                AssistantAction.Oven(it, dto.preheatSeconds?.takeIf { s -> s > 0 } ?: DEFAULT_PREHEAT)
            }
            else -> null
        }

        /** Proposition de l'atelier ; null si un changement est d'un type inconnu. */
        fun toProposal(dto: ProposalDto): RevisionProposal? {
            val changes = dto.changes.map { change ->
                val target = LineTarget.entries.find { it.code == change.target } ?: return null
                val op = LineOp.entries.find { it.code == change.op } ?: return null
                LineChange(target, op, change.n, change.text)
            }
            return RevisionProposal(dto.title, dto.servings, dto.prepMin, dto.cookMin, changes)
        }

        /** Étapes réécrites d'un remplacement, par index (0 = première) ; texte vide ignoré. */
        private fun rewritten(dto: AskActionDto): Map<Int, String> = dto.steps.orEmpty()
            .filter { it.step >= 1 && it.text.isNotBlank() }
            .associate { it.step - 1 to it.text.trim() }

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
