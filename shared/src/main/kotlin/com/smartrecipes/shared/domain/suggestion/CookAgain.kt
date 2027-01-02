package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.normalization.DietRules
import com.smartrecipes.shared.domain.normalization.TagVocabulary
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
 * d'un jour à l'autre (mélange stable sur la date) pour ne pas proposer toujours les mêmes.
 *
 * Depuis le 2027-01-01, seulement ce qui convient à ce soir ([TonightRules]) et au foyer, une seule
 * fois chaque plat (copies du même titre), en variant l'ingrédient principal. Pur.
 */
object CookAgain {

    /** Une recette faite il y a moins de deux semaines n'est pas reproposée. */
    const val MIN_DAYS_SINCE_COOKED = 14L

    /** Une recette enregistrée depuis moins d'une semaine n'est pas encore « jamais cuisinée ». */
    const val MIN_DAYS_SAVED = 7L

    private const val MAX_NEVER_COOKED = 2
    private const val GOOD_RATING = 4
    private const val LONG_AGO_DAYS = 90L

    /** Moins fort qu'un favori : un favori passe même s'il ressemble au plat précédent. */
    private const val SAME_MAIN_PENALTY = 1.5

    private class Scored(val suggestion: CookAgainSuggestion, val score: Double) {
        val title = titleKey(suggestion.recipe)
        val mains = WeekPlanner.mains(suggestion.recipe)
    }

    fun suggest(
        recipes: List<Recipe>,
        states: List<UserRecipeState>,
        now: Instant,
        today: LocalDate,
        limit: Int = 6,
        household: Set<DietFlag> = emptySet()
    ): List<CookAgainSuggestion> {
        if (limit <= 0) return emptyList()
        val (again, never) = ranked(recipes, states, now, today, household)
        // Les jamais cuisinées complètent quand il y a peu de recettes à refaire.
        val neverCount = minOf(MAX_NEVER_COOKED, limit / 2, never.size)
        val chosen = mutableListOf<Scored>()
        pick(again, limit - neverCount, chosen)
        pick(never, limit - chosen.size, chosen)
        return chosen.map { it.suggestion }
    }

    /** Tout ce qui convient à ce soir, le plus apprécié d'abord : le choix de l'IA part de là. */
    fun candidates(
        recipes: List<Recipe>,
        states: List<UserRecipeState>,
        now: Instant,
        today: LocalDate,
        household: Set<DietFlag> = emptySet()
    ): List<CookAgainSuggestion> {
        val (again, never) = ranked(recipes, states, now, today, household)
        return (again + never).map { it.suggestion }
    }

    /** Titre comparable : deux copies d'une recette sont le même plat. */
    fun titleKey(recipe: Recipe): String = TagVocabulary.key(recipe.title)

    private fun ranked(
        recipes: List<Recipe>,
        states: List<UserRecipeState>,
        now: Instant,
        today: LocalDate,
        household: Set<DietFlag>
    ): Pair<List<Scored>, List<Scored>> {
        val stateOf = states.associateBy { it.recipeId }
        fun daysSince(recipe: Recipe) = stateOf[recipe.id]?.lastCookedAt?.let { Duration.between(it, now).toDays() }
        // Un plat fait récemment écarte aussi ses copies.
        val recent = recipes.filter { r -> daysSince(r)?.let { it < MIN_DAYS_SINCE_COOKED } == true }
            .mapTo(mutableSetOf(), ::titleKey)
        val again = mutableListOf<Scored>()
        val never = mutableListOf<Scored>()
        for (recipe in recipes) {
            if (recipe.ingredients.isEmpty() && recipe.steps.isEmpty()) continue
            if (titleKey(recipe) in recent || !suits(recipe, today, household)) continue
            val state = stateOf[recipe.id]
            val days = daysSince(recipe)
            if (days != null || recipe.cookedCount > 0) {
                val reason = when {
                    state?.isFavorite == true -> CookAgainReason.FAVORITE
                    (state?.personalRating ?: 0) >= GOOD_RATING -> CookAgainReason.LIKED
                    else -> CookAgainReason.AGAIN
                }
                again += Scored(CookAgainSuggestion(recipe, reason, days), score(recipe, state, days, today))
            } else if (Duration.between(recipe.createdAt, now).toDays() >= MIN_DAYS_SAVED) {
                val favorite = if (state?.isFavorite == true) 1.0 else 0.0
                never += Scored(
                    CookAgainSuggestion(recipe, CookAgainReason.NEVER_COOKED, null),
                    favorite + shuffle(recipe.id, today)
                )
            }
        }
        val best = again.sortedByDescending { it.score }.distinctBy { it.title }
        val known = best.mapTo(mutableSetOf()) { it.title }
        return best to never.sortedByDescending { it.score }.distinctBy { it.title }.filter { it.title !in known }
    }

    private fun suits(recipe: Recipe, today: LocalDate, household: Set<DietFlag>): Boolean =
        TonightRules.suits(recipe.title, recipe.tags, minutes(recipe), today) &&
            DietRules.conflicts(recipe, household).isEmpty()

    /** Durée totale, sinon préparation + cuisson ; null si rien n'est connu. */
    fun minutes(recipe: Recipe): Int? = recipe.totalTimeMin
        ?: listOfNotNull(recipe.prepTimeMin, recipe.cookTimeMin).takeIf { it.isNotEmpty() }?.sum()

    /** Ajoute à [chosen] [count] recettes de [from], le meilleur score d'abord, sans répéter l'ingrédient principal. */
    private fun pick(from: List<Scored>, count: Int, chosen: MutableList<Scored>) {
        val left = from.toMutableList()
        repeat(count) {
            val next = left.maxByOrNull { candidate ->
                val same = chosen.count { it.mains.intersect(candidate.mains).isNotEmpty() }
                candidate.score - same * SAME_MAIN_PENALTY
            } ?: return
            left -= next
            chosen += next
        }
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
