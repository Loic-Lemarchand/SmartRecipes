package com.smartrecipes.shared.data.mapping

import com.smartrecipes.shared.data.remote.dto.ParsedIngredientDto
import com.smartrecipes.shared.data.remote.dto.ParsedRecipeDto
import com.smartrecipes.shared.data.remote.dto.ParsedStepDto
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.ParsedIngredient
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.ParsedStep

/** Convertit la réponse brute de parse-recipe vers le modèle de domaine [ParsedRecipe] (§10.2). */
object ParsedRecipeMapper {

    fun toDomain(dto: ParsedRecipeDto): ParsedRecipe = ParsedRecipe(
        title = dto.title,
        description = dto.description,
        notes = dto.notes?.trim()?.ifEmpty { null },
        servings = dto.servings,
        prepTimeMin = dto.prepTime,
        cookTimeMin = dto.cookTime,
        totalTimeMin = dto.totalTime,
        difficulty = dto.difficulty?.let { runCatching { Difficulty.valueOf(it) }.getOrNull() },
        cuisine = dto.cuisine,
        sourceUrl = dto.sourceUrl,
        sourceName = dto.sourceName,
        imageUrl = dto.imageUrl,
        language = dto.language,
        tags = dto.tags,
        ingredients = dto.ingredients.map(::ingredient),
        steps = dto.steps.sortedBy { it.order }.map(::step),
        confidence = dto.confidence,
        dietFlags = dto.dietFlags.mapNotNull { runCatching { DietFlag.valueOf(it) }.getOrNull() }.toSet()
    )

    private fun ingredient(dto: ParsedIngredientDto): ParsedIngredient = ParsedIngredient(
        group = dto.group,
        quantity = dto.quantity?.let { formatQuantity(it) },
        unit = dto.unit,
        name = dto.name,
        note = dto.note,
        originalText = null
    )

    private fun step(dto: ParsedStepDto): ParsedStep = ParsedStep(
        text = dto.text,
        timerSeconds = dto.timerSeconds
    )

    /**
     * Rend une quantité numérique sous forme textuelle pour
     * [com.smartrecipes.shared.domain.normalization.QuantityParser].
     */
    private fun formatQuantity(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}
