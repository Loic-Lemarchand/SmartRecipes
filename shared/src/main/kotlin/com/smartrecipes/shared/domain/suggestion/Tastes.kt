package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState
import java.time.Duration
import java.time.Instant

/** Habitudes de l'utilisateur, en titres de recettes, pour les suggestions choisies par l'IA. Pur. */
object Tastes {
    private const val RECENT_DAYS = 7L
    private const val MAX_LIKES = 20
    private const val GOOD_RATING = 4
    private const val OFTEN = 2

    /** Plats cuisinés ces derniers jours, le plus récent d'abord. */
    fun recent(library: List<Recipe>, states: List<UserRecipeState>, now: Instant): List<String> {
        val titles = library.associate { it.id to it.title }
        return states
            .filter { s -> s.lastCookedAt?.let { Duration.between(it, now).toDays() < RECENT_DAYS } == true }
            .sortedByDescending { it.lastCookedAt }
            .mapNotNull { titles[it.recipeId] }
    }

    /** Recettes préférées : favoris, bonnes notes, refaites ; à défaut, les dernières enregistrées. */
    fun likes(library: List<Recipe>, states: List<UserRecipeState>): List<String> {
        val stateOf = states.associateBy { it.recipeId }
        fun score(recipe: Recipe): Int {
            val state = stateOf[recipe.id]
            val favorite = if (state?.isFavorite == true) 3 else 0
            val rated = if ((state?.personalRating ?: 0) >= GOOD_RATING) 2 else 0
            return favorite + rated + if (recipe.cookedCount >= OFTEN) 1 else 0
        }
        return library
            .sortedWith(compareByDescending<Recipe>(::score).thenByDescending { it.createdAt })
            .distinctBy(CookAgain::titleKey)
            .take(MAX_LIKES)
            .map { it.title }
    }
}
