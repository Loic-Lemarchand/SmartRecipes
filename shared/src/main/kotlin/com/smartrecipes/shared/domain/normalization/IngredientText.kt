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
        // Œufs pesés : « 4 œufs (200 g) » plutôt que « 200 g œufs » (EggCount).
        eggCount(ingredient, system, recipeServings, requestedServings)?.let { count ->
            return listOf(count, ingredient.name, "($quantity)", ingredient.note.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(" ")
        }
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
     * Quantité seule, pour les listes qui affichent le nom à part (fiche, livre de recettes) :
     * « 200 g », « 3 pots », et pour des œufs pesés « 4 (200 g) ».
     */
    fun quantity(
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
        val count = eggCount(ingredient, system, recipeServings, requestedServings) ?: return quantity
        return "$count ($quantity)"
    }

    /** Nombre d'œufs d'un ingrédient pesé, mis à l'échelle et arrondi au ½ ; null si ce n'en est pas un. */
    private fun eggCount(
        ingredient: Ingredient,
        system: UnitSystem,
        recipeServings: Int?,
        requestedServings: Int?
    ): String? {
        val pieces = EggCount.pieces(ingredient) ?: return null
        return QuantityFormatter.format(pieces, null, system, recipeServings, requestedServings)
            .takeIf { it.isNotEmpty() }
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
