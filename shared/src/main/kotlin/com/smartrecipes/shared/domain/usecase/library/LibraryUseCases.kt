package com.smartrecipes.shared.domain.usecase.library

import com.smartrecipes.shared.domain.fridge.FridgeMatch
import com.smartrecipes.shared.domain.fridge.FridgeMatcher
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import kotlinx.coroutines.flow.Flow

/** Observe la bibliothèque (filtres et tris appliqués côté data), design §11.1. */
class ObserveLibrary(private val repository: RecipeRepository) {
    operator fun invoke(): Flow<List<Recipe>> = repository.observeAll()
}

/** Calcule les recettes réalisables depuis le contenu du frigo (design §11.2). */
class MatchFridge(
    private val repository: RecipeRepository,
    private val preferences: PreferencesRepository,
    private val matcher: FridgeMatcher = FridgeMatcher(),
) {
    operator fun invoke(recipes: List<Recipe>, entries: List<String>, pantryStaples: Set<String>): List<FridgeMatch> =
        matcher.match(recipes, entries, pantryStaples)
}
