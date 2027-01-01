package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.IngredientId
import com.smartrecipes.shared.domain.model.Recipe

/**
 * « Ajouter aux courses » depuis la fiche d'une recette : les ingrédients cochés sont ceux que l'on
 * a déjà, seuls les autres partent dans la liste, pour le nombre de personnes affiché. Pur et testable.
 */
object RecipeShopping {

    /**
     * Sélection à ajouter à la liste, ou null s'il ne reste rien (tout est coché, recette sans
     * ingrédient). [servings] ≤ 0 (portions inconnues) : quantités de la recette telles quelles.
     */
    fun selection(recipe: Recipe, have: Set<IngredientId>, servings: Int): RecipeSelection? {
        val wanted = recipe.ingredients.filter { it.id !in have && it.name.isNotBlank() }
        if (wanted.isEmpty()) return null
        val people = servings.takeIf { it > 0 } ?: recipe.servings ?: 1
        return RecipeSelection(recipe.copy(ingredients = wanted), people)
    }

    /** Noms des ingrédients cochés ([have]), à ranger dans Mon frigo. */
    fun owned(recipe: Recipe, have: Set<IngredientId>): List<String> =
        recipe.ingredients.filter { it.id in have && it.name.isNotBlank() }.map { it.name.trim() }
}
