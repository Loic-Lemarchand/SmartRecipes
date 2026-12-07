package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UserRecipeState
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Pourquoi une recette est proposée. */
enum class CookAgainReason { FAVORITE, LIKED, AGAIN, NEVER_COOKED }

/** Une proposition « Ce soir ? » : la recette, la raison, et depuis combien de jours elle n'a pas été faite. */
data class CookAgainSuggestion(val recipe: Recipe, val reason: CookAgainReason, val daysSinceCooked: Long?)

/**
 * « Cuisiner à nouveau » (2026-12-07) : propositions tirées de la bibliothèque de l'utilisateur.
 * D'abord les recettes déjà faites et appréciées qu'on n'a pas refaites depuis un moment (favoris
 * et bonnes notes en tête), puis une ou deux recettes enregistrées jamais cuisinées. L'ordre varie
 * d'un jour à l'autre (mélange stable sur la date) pour ne pas proposer toujours les mêmes. Pur.
 */
object CookAgain {

    /** Une recette faite il y a moins de deux semaines n'est pas reproposée. */
    const val MIN_DAYS_SINCE_COOKED = 14L

    /** Une recette enregistrée depuis moins d'une semaine n'est pas encore « jamais cuisinée ». */
    const val MIN_DAYS_SAVED = 7L

    private const val MAX_NEVER_COOKED = 2
    private const val GOOD_RATING = 4
    private const val LONG_AGO_DAYS = 90L

    fun suggest(
        recipes: List<Recipe>,
        states: List<UserRecipeState>,
        now: Instant,
        today: LocalDate,
        limit: Int = 6
    ): List<CookAgainSuggestion> {
        if (limit <= 0) return emptyList()
        val stateOf = states.associateBy { it.recipeId }
        val again = mutableListOf<Pair<CookAgainSuggestion, Double>>()
        val never = mutableListOf<Pair<CookAgainSuggestion, Double>>()
        for (recipe in recipes) {
            if (recipe.ingredients.isEmpty() && recipe.steps.isEmpty()) continue
            val state = stateOf[recipe.id]
            val lastCooked = state?.lastCookedAt
            val cooked = lastCooked != null || recipe.cookedCount > 0
            if (cooked) {
                val days = lastCooked?.let { Duration.between(it, now).toDays() }
                if (days != null && days < MIN_DAYS_SINCE_COOKED) continue
                val reason = when {
                    state?.isFavorite == true -> CookAgainReason.FAVORITE
                    (state?.personalRating ?: 0) >= GOOD_RATING -> CookAgainReason.LIKED
                    else -> CookAgainReason.AGAIN
                }
                again += CookAgainSuggestion(recipe, reason, days) to score(recipe, state, days, today)
            } else if (Duration.between(recipe.createdAt, now).toDays() >= MIN_DAYS_SAVED) {
                val favorite = if (state?.isFavorite == true) 1.0 else 0.0
                never += CookAgainSuggestion(recipe, CookAgainReason.NEVER_COOKED, null) to
                    favorite + shuffle(recipe.id, today)
            }
        }
        val neverPart = never.sortedByDescending { it.second }.take(minOf(MAX_NEVER_COOKED, limit / 2))
        val againPart = again.sortedByDescending { it.second }.take(limit - neverPart.size)
        val chosenNever = neverPart.map { it.first }
        val chosenAgain = againPart.map { it.first }
        // Les jamais cuisinées complètent quand il y a peu de recettes à refaire.
        val extraNever = never.sortedByDescending { it.second }
            .drop(neverPart.size)
            .take(limit - chosenAgain.size - chosenNever.size)
            .map { it.first }
        return chosenAgain + chosenNever + extraNever
    }

    private fun score(recipe: Recipe, state: UserRecipeState?, days: Long?, today: LocalDate): Double {
        val favorite = if (state?.isFavorite == true) 3.0 else 0.0
        val rating = (state?.personalRating ?: 3) - 3.0
        val habit = minOf(recipe.cookedCount, 3) * 0.2
        val waited = minOf(days ?: LONG_AGO_DAYS, LONG_AGO_DAYS) / LONG_AGO_DAYS.toDouble()
        // Variation du jour plus faible que l'écart d'une note : un favori reste devant.
        return favorite + rating + habit + waited + shuffle(recipe.id, today) / 2
    }

    /** Petit écart stable pour la journée (0 à 1) : l'ordre change chaque jour, pas à chaque ouverture. */
    private fun shuffle(id: RecipeId, today: LocalDate): Double {
        val h = (id.toString() + today.toString()).hashCode()
        return (h.toLong() and 0xFFFF) / 65_535.0
    }
}
