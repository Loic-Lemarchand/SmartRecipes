package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.QuantityParser
import com.smartrecipes.shared.domain.normalization.StepQuantities
import java.time.Instant
import java.util.UUID

/**
 * Remplacement d'un ingrédient proposé par l'assistant (« 80 g d'huile neutre » au lieu du beurre),
 * dans la recette elle-même ou dans une copie, avec les étapes qui le nommaient réécrites par l'IA.
 */
object RecipeSubstitution {

    /**
     * Recette où l'ingrédient [index] (ordre d'affichage) devient [line], analysée comme une saisie
     * (quantité, unité, nom) ; même id, même position, même groupe. [steps] : nouveau texte des
     * étapes par index (ordre d'affichage), un index absent ou un texte vide est ignoré. Null si
     * [index] n'existe pas ou si [line] est vide.
     */
    fun apply(
        recipe: Recipe,
        index: Int,
        line: String,
        steps: Map<Int, String> = emptyMap(),
        now: Instant = Instant.now()
    ): Recipe? {
        val text = line.trim()
        val ordered = recipe.ingredients.sortedBy { it.position }
        val target = ordered.getOrNull(index) ?: return null
        if (text.isEmpty()) return null
        val replaced = parse(target, text)
        val rewritten = recipe.steps.sortedBy { it.position }.withIndex()
            .mapNotNull { (i, step) -> steps[i]?.trim()?.takeIf { it.isNotEmpty() }?.let { step.id to it } }
            .toMap()
        val changed = recipe.copy(
            ingredients = recipe.ingredients.map { if (it.id == target.id) replaced else it },
            steps = recipe.steps.map { step -> rewritten[step.id]?.let { step.copy(text = it) } ?: step },
            updatedAt = now
        )
        // Même ingrédient, autre quantité : les étapes que l'assistant n'a pas réécrites suivent.
        return StepQuantities.follow(recipe, changed)
    }

    /**
     * Copie privée de [recipe] avec le remplacement, titrée [title] (« Gâteau (variante) ») : ids
     * neufs, sans photo (le fichier appartient à l'originale), jamais cuisinée.
     */
    fun copy(
        recipe: Recipe,
        index: Int,
        line: String,
        title: String,
        steps: Map<Int, String> = emptyMap(),
        now: Instant = Instant.now()
    ): Recipe? {
        val changed = apply(recipe, index, line, steps, now) ?: return null
        return variant(changed, title, now)
    }

    /** Recette privée neuve tirée de [recipe] : ids neufs, sans photo, jamais cuisinée. */
    internal fun variant(recipe: Recipe, title: String, now: Instant): Recipe = recipe.copy(
        id = UUID.randomUUID(),
        title = title,
        forkedFromId = null,
        imagePath = null,
        thumbPath = null,
        imageCredit = null,
        ingredients = recipe.ingredients.map { it.copy(id = UUID.randomUUID()) },
        steps = recipe.steps.map { it.copy(id = UUID.randomUUID()) },
        cookedCount = 0,
        createdAt = now,
        updatedAt = now
    )

    /** Ligne [text] analysée comme une saisie (quantité, unité, nom) ; id, position et groupe de [target]. */
    internal fun parse(target: Ingredient, text: String): Ingredient {
        val parsed = QuantityParser.parse(text)
        val name = parsed.name.ifBlank { text }
        return target.copy(
            quantity = parsed.quantity,
            quantityMax = parsed.quantityMax,
            unit = parsed.unit,
            name = name,
            note = parsed.note,
            originalText = text,
            normalizedName = IngredientNameNormalizer.normalize(name),
            customUnit = parsed.customUnit
        )
    }
}
