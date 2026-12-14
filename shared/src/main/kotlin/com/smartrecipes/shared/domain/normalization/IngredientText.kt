package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.UnitSystem

/**
 * Ligne lisible d'un ingrédient : « 200 g farine », « 3 pots de farine », « 1 ½ citron »,
 * « sel selon le goût ». Sert à l'éditeur, à l'assistant IA et à la montre.
 */
object IngredientText {

    private const val VOWELS = "aeiouyhàâäéèêëîïôöùûüœ"

    fun line(
        ingredient: Ingredient,
        system: UnitSystem = UnitSystem.METRIC,
        recipeServings: Int? = null,
        requestedServings: Int? = null
    ): String {
        val quantity = QuantityFormatter.format(
            ingredient.quantity,
            ingredient.unit,
            system,
            recipeServings,
            requestedServings,
            customUnit = ingredient.customUnit
        )
        val name = if (ingredient.customUnit != null && quantity.isNotEmpty()) {
            withLiaison(
                ingredient.name
            )
        } else {
            ingredient.name
        }
        return listOf(quantity, name, ingredient.note.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
    }

    /**
     * « de farine », « d'huile » : liaison après une unité libre (« 3 pots de farine ») ; en anglais
     * « of flour » (« 3 jars of flour »).
     */
    fun withLiaison(name: String): String {
        if (!QuantityFormatter.isFrench()) return "of $name"
        val first = name.firstOrNull()?.lowercaseChar() ?: return name
        return if (first in VOWELS) "d'$name" else "de $name"
    }
}
