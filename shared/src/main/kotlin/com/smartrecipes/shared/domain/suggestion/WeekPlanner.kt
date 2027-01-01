package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.fridge.FridgeMatcher
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.normalization.DietRules
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * « Proposer ma semaine » (2026-12-07, #7 de l'étude) : remplit les jours sans repas avec des plats
 * de la bibliothèque de l'utilisateur, sans IA ni réseau. Préfère les favoris et bonnes notes, ce
 * que permet Mon frigo, les recettes pas faites depuis longtemps ; varie l'ingrédient principal d'un
 * jour à l'autre ; écarte ce qui contredit les régimes du foyer et ce qui n'est pas un plat (dessert,
 * sauce, boisson…). Ordre stable dans la journée. Pur et testable.
 */
object WeekPlanner {

    private val NOT_A_MAIN = setOf(
        "dessert",
        "sauce",
        "boisson",
        "apéritif",
        "pain",
        "petit-déjeuner",
        "goûter",
        "accompagnement"
    ).map(TagVocabulary::key).toSet()
    private val MAIN_INGREDIENTS = listOf(
        "poulet", "bœuf", "porc", "agneau", "canard", "poisson", "fruits de mer", "pâtes", "riz", "légumineuses"
    ).map(TagVocabulary::key).toSet()

    private const val RECENT_DAYS = 14L
    private const val FRIDGE_WEIGHT = 2.0

    // Plus fort qu'un favori : la variété passe avant (deux poulets de suite seulement faute d'autre plat).
    private const val SAME_MAIN_PENALTY = 3.0

    fun propose(
        library: List<Recipe>,
        states: List<UserRecipeState>,
        fridge: List<String>,
        household: Set<DietFlag>,
        emptyDays: List<LocalDate>,
        previousDay: (LocalDate) -> RecipeId?,
        now: Instant,
        today: LocalDate
    ): Map<LocalDate, Recipe> {
        val stateOf = states.associateBy { it.recipeId }
        val candidates = library.filter { recipe ->
            recipe.ingredients.isNotEmpty() && recipe.steps.isNotEmpty() &&
                recipe.tags.none { TagVocabulary.key(it) in NOT_A_MAIN } &&
                DietRules.conflicts(recipe, household).isEmpty()
        }
        if (candidates.isEmpty()) return emptyMap()
        val fridgeShare = fridgeShares(candidates, fridge)
        val base = candidates.associate {
            it.id to baseScore(it, stateOf[it.id], fridgeShare[it.id] ?: 0.0, now, today)
        }
        val byId = library.associateBy { it.id }
        val chosen = LinkedHashMap<LocalDate, Recipe>()
        for (day in emptyDays.sorted()) {
            val before = chosen[day.minusDays(1)] ?: previousDay(day)?.let(byId::get)
            val pick = candidates
                .filter { candidate -> chosen.values.none { it.id == candidate.id } }
                .maxByOrNull { base.getValue(it.id) - if (sameMain(it, before)) SAME_MAIN_PENALTY else 0.0 }
                ?: break
            chosen[day] = pick
        }
        return chosen
    }

    private fun fridgeShares(recipes: List<Recipe>, fridge: List<String>): Map<RecipeId, Double> {
        if (fridge.isEmpty()) return emptyMap()
        return FridgeMatcher(basics = emptySet()).match(recipes, fridge).associate { m ->
            m.recipeId to m.matchedCount.toDouble() / (m.matchedCount + m.missingCount).coerceAtLeast(1)
        }
    }

    private fun baseScore(
        recipe: Recipe,
        state: UserRecipeState?,
        fridge: Double,
        now: Instant,
        today: LocalDate
    ): Double {
        val favorite = if (state?.isFavorite == true) 2.0 else 0.0
        val rating = ((state?.personalRating ?: 3) - 3) * 0.8
        val days = state?.lastCookedAt?.let { Duration.between(it, now).toDays() }
        val recency = if (days != null && days < RECENT_DAYS) -2.0 else 0.0
        val shuffle = ((recipe.id.toString() + today).hashCode().toLong() and 0xFFFF) / 65_535.0
        return favorite + rating + recency + fridge * FRIDGE_WEIGHT + shuffle
    }

    /** Ingrédients principaux d'après les étiquettes (aussi pour « Ce soir ? »). */
    internal fun mains(recipe: Recipe): Set<String> =
        recipe.tags.map(TagVocabulary::key).filter { it in MAIN_INGREDIENTS }.toSet()

    private fun sameMain(recipe: Recipe, other: Recipe?): Boolean =
        other != null && mains(recipe).intersect(mains(other)).isNotEmpty()
}
