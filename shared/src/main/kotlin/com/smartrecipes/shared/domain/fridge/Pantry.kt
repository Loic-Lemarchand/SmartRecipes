package com.smartrecipes.shared.domain.fridge

import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.shopping.RecipeSelection

/**
 * « Mon frigo » comme placard (2026-12-07, #6 de l'étude) : ce qui y est ne part pas dans la liste
 * de courses, et ce qui est acheté (coché puis rangé) y entre. Même rapprochement des noms que la
 * recherche « Mon frigo » ([FridgeMatcher] : nom égal, mot entier ou nom très proche). Pur.
 */
object Pantry {

    private val matcher = FridgeMatcher(basics = emptySet())

    /** Clés d'ingrédients des [selections] déjà dans le frigo : à passer comme `pantryStaples` à la fusion. */
    fun inFridge(selections: List<RecipeSelection>, fridge: List<String>): Set<String> {
        if (fridge.isEmpty()) return emptySet()
        return selections.flatMap { it.recipe.ingredients }
            .map { it.normalizedName?.takeIf(String::isNotBlank) ?: IngredientNameNormalizer.normalize(it.name) }
            .filter { it.isNotBlank() && matcher.isAvailable(it, fridge) }
            .toSet()
    }

    /** Frigo après rangement des courses : [bought] ajoutés à la fin, sans doublon (accents et casse ignorés). */
    fun withBought(fridge: List<String>, bought: List<String>): List<String> {
        val known = fridge.map(IngredientNameNormalizer::normalize).toMutableSet()
        val added = bought.map { it.trim() }
            .filter { it.isNotEmpty() && known.add(IngredientNameNormalizer.normalize(it)) }
        return fridge + added
    }
}
