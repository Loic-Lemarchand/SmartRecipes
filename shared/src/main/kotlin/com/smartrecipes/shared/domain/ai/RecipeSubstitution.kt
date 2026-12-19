package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.QuantityParser
import java.time.Instant
import java.util.UUID

/**
 * Remplacement d'un ingrédient proposé par l'assistant (« 80 g d'huile neutre » au lieu du beurre),
 * dans la recette elle-même ou dans une copie. Le texte des étapes n'est pas réécrit.
 */
object RecipeSubstitution {

    /**
     * Recette où l'ingrédient [index] (ordre d'affichage) devient [line], analysée comme une saisie
     * (quantité, unité, nom) ; même id, même position, même groupe. Null si [index] n'existe pas
     * ou si [line] est vide.
     */
    fun apply(recipe: Recipe, index: Int, line: String, now: Instant = Instant.now()): Recipe? {
        val text = line.trim()
        val ordered = recipe.ingredients.sortedBy { it.position }
        val target = ordered.getOrNull(index) ?: return null
        if (text.isEmpty()) return null
        val replaced = parse(target, text)
        return recipe.copy(
            ingredients = recipe.ingredients.map { if (it.id == target.id) replaced else it },
            updatedAt = now
        )
    }

    /**
     * Copie privée de [recipe] avec le remplacement, titrée [title] (« Gâteau (variante) ») : ids
     * neufs, sans photo (le fichier appartient à l'originale), jamais cuisinée.
     */
    fun copy(recipe: Recipe, index: Int, line: String, title: String, now: Instant = Instant.now()): Recipe? {
        val changed = apply(recipe, index, line, now) ?: return null
        return changed.copy(
            id = UUID.randomUUID(),
            title = title,
            forkedFromId = null,
            imagePath = null,
            thumbPath = null,
            imageCredit = null,
            ingredients = changed.ingredients.map { it.copy(id = UUID.randomUUID()) },
            steps = changed.steps.map { it.copy(id = UUID.randomUUID()) },
            cookedCount = 0,
            createdAt = now,
            updatedAt = now
        )
    }

    private fun parse(target: Ingredient, text: String): Ingredient {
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
