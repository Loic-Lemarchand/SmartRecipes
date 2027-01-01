package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState

/** Tableau des recettes épinglées « à faire » (2027-01-01). Pur. */
object PinnedBoard {

    /** Recettes épinglées, la dernière épinglée d'abord. */
    fun of(recipes: List<Recipe>, states: List<UserRecipeState>): List<Recipe> {
        val pinnedAt = states.mapNotNull { state -> state.pinnedAt?.let { state.recipeId to it } }.toMap()
        return recipes.filter { it.id in pinnedAt }.sortedByDescending { pinnedAt.getValue(it.id) }
    }
}
