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
 *
 * Depuis le 2027-01-01, chaque jour reçoit un plat qui lui convient ([TonightRules] : temps, saison, pas de
 * repas de fête un soir ordinaire), jamais deux copies du même plat, et l'IA choisit d'abord (`chosen`) ;
 * ces règles vérifient son choix et complètent les jours qu'elle a laissés.
 */
object WeekPlanner {

    private val MAIN_INGREDIENTS = listOf(
        "poulet", "bœuf", "porc", "agneau", "canard", "poisson", "fruits de mer", "pâtes", "riz", "légumineuses"
    ).map(TagVocabulary::key).toSet()

    private const val RECENT_DAYS = 14L
    private const val FRIDGE_WEIGHT = 2.0

    // Plus fort qu'un favori : la variété passe avant (deux poulets de suite seulement faute d'autre plat).
    private const val SAME_MAIN_PENALTY = 3.0

    /**
     * [chosen] : choix de l'IA par jour ; [planned] : titres déjà au planning cette semaine, à ne pas
     * proposer une deuxième fois.
     */
    fun propose(
        library: List<Recipe>,
        states: List<UserRecipeState>,
        fridge: List<String>,
        household: Set<DietFlag>,
        emptyDays: List<LocalDate>,
        previousDay: (LocalDate) -> RecipeId?,
        now: Instant,
        today: LocalDate,
        chosen: Map<LocalDate, RecipeId> = emptyMap(),
        planned: List<String> = emptyList()
    ): Map<LocalDate, Recipe> {
        val candidates = scored(library, states, fridge, household, now, today)
        val byId = library.associateBy { it.id }
        val used = planned.mapTo(mutableSetOf(), TagVocabulary::key)
        val reserved = chosen.values.mapNotNullTo(mutableSetOf()) { id -> byId[id]?.let(CookAgain::titleKey) }
        val proposal = LinkedHashMap<LocalDate, Recipe>()
        for (day in emptyDays.sorted()) {
            val before = proposal[day.minusDays(1)] ?: previousDay(day)?.let(byId::get)
            val free = candidates.filter { (recipe, _) -> CookAgain.titleKey(recipe) !in used && suits(recipe, day) }
            val pick = free.firstOrNull { it.first.id == chosen[day] }
                ?: free.filter { CookAgain.titleKey(it.first) !in reserved }
                    .maxByOrNull { (recipe, score) -> score - if (sameMain(recipe, before)) SAME_MAIN_PENALTY else 0.0 }
                ?: continue
            proposal[day] = pick.first
            used += CookAgain.titleKey(pick.first)
        }
        return proposal
    }

    /** Recettes parmi lesquelles l'IA choisit : celles qui conviennent à un des jours vides, la meilleure d'abord. */
    fun candidates(
        library: List<Recipe>,
        states: List<UserRecipeState>,
        fridge: List<String>,
        household: Set<DietFlag>,
        emptyDays: List<LocalDate>,
        now: Instant,
        today: LocalDate,
        planned: List<String> = emptyList()
    ): List<Recipe> {
        val used = planned.mapTo(mutableSetOf(), TagVocabulary::key)
        return scored(library, states, fridge, household, now, today)
            .filter { (recipe, _) -> emptyDays.any { suits(recipe, it) } }
            .sortedByDescending { it.second }
            .map { it.first }
            .filter { used.add(CookAgain.titleKey(it)) }
    }

    private fun suits(recipe: Recipe, day: LocalDate): Boolean =
        TonightRules.suits(recipe.title, recipe.tags, CookAgain.minutes(recipe), day)

    private fun scored(
        library: List<Recipe>,
        states: List<UserRecipeState>,
        fridge: List<String>,
        household: Set<DietFlag>,
        now: Instant,
        today: LocalDate
    ): List<Pair<Recipe, Double>> {
        val stateOf = states.associateBy { it.recipeId }
        val candidates = library.filter { recipe ->
            recipe.ingredients.isNotEmpty() && recipe.steps.isNotEmpty() &&
                DietRules.conflicts(recipe, household).isEmpty()
        }
        val fridgeShare = fridgeShares(candidates, fridge)
        return candidates.map { it to baseScore(it, stateOf[it.id], fridgeShare[it.id] ?: 0.0, now, today) }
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
