package com.smartrecipes.mobile.planning

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.shopping.PlanContribution
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlinx.serialization.Serializable

/** Un repas prévu : une recette et le nombre de personnes. */
@Serializable
data class PlannedMeal(
    val id: String,
    val recipeId: String,
    val servings: Int,
    /** Titre de la recette (S28 : un membre de la famille n'a pas forcément la recette). */
    val title: String = ""
)

/**
 * Ce que le planning d'une semaine a mis dans la liste [listId] (voir [PlanContribution]) : clé
 * « nom|dimension » → quantité en unités de base, et les recettes prévues à ce moment-là.
 */
@Serializable
data class PlanShoppingRecord(
    val listId: String,
    val amounts: Map<String, Double?> = emptyMap(),
    val recipeIds: List<String> = emptyList()
)

/**
 * Planning des repas, par jour (date ISO « 2026-11-04 »). [shopping] : par semaine (lundi ISO), ce
 * que le planning a ajouté à la liste de courses ; présent, la liste suit le planning.
 */
@Serializable
data class WeekPlan(
    val days: Map<String, List<PlannedMeal>> = emptyMap(),
    val shopping: Map<String, PlanShoppingRecord> = emptyMap()
) {

    fun meals(day: LocalDate): List<PlannedMeal> = days[day.toString()].orEmpty()

    fun add(day: LocalDate, recipe: Recipe, defaultServings: Int = DEFAULT_SERVINGS, servings: Int? = null): WeekPlan {
        val people = (servings ?: recipe.servings ?: defaultServings).coerceIn(1, MAX_SERVINGS)
        val meal = PlannedMeal(UUID.randomUUID().toString(), recipe.id.toString(), people, recipe.title)
        return put(day, meals(day) + meal)
    }

    fun remove(day: LocalDate, mealId: String): WeekPlan = put(day, meals(day).filterNot { it.id == mealId })

    fun setServings(day: LocalDate, mealId: String, servings: Int): WeekPlan {
        val clamped = servings.coerceIn(1, MAX_SERVINGS)
        return put(day, meals(day).map { if (it.id == mealId) it.copy(servings = clamped) else it })
    }

    /** Repas d'une semaine (lundi → dimanche). */
    fun mealsOfWeek(monday: LocalDate): List<PlannedMeal> = weekDays(monday).flatMap(::meals)

    /**
     * Sélections pour la liste de courses : une par repas de la semaine dont la recette existe
     * encore ; une recette prévue deux fois compte deux fois (les quantités sont cumulées).
     */
    fun selections(monday: LocalDate, library: List<Recipe>): List<RecipeSelection> {
        val byId = library.associateBy { it.id.toString() }
        return mealsOfWeek(monday).mapNotNull { meal ->
            byId[meal.recipeId]?.let { RecipeSelection(it, meal.servings) }
        }
    }

    /** La liste de courses de la semaine a été créée : elle suit maintenant le planning. */
    fun followsShopping(monday: LocalDate): Boolean = monday.toString() in shopping

    /** Ce que le planning de la semaine a déjà mis dans la liste [listId] (rien pour une autre liste). */
    fun contribution(monday: LocalDate, listId: UUID): PlanContribution =
        shopping[monday.toString()]?.takeIf { it.listId == listId.toString() }?.let { record ->
            PlanContribution(
                amounts = record.amounts,
                recipeIds = record.recipeIds.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }.toSet()
            )
        } ?: PlanContribution()

    fun withShopping(monday: LocalDate, listId: UUID, contribution: PlanContribution): WeekPlan = copy(
        shopping = shopping + (
            monday.toString() to PlanShoppingRecord(
                listId = listId.toString(),
                amounts = contribution.amounts,
                recipeIds = contribution.recipeIds.map { it.toString() }
            )
            )
    )

    /** Les jours passés de plus de 4 semaines sont oubliés. */
    fun pruned(today: LocalDate): WeekPlan {
        val oldest = today.minusWeeks(KEEP_WEEKS)
        return WeekPlan(
            days = days.filter { (day, meals) -> meals.isNotEmpty() && LocalDate.parse(day) >= oldest },
            shopping = shopping.filterKeys { LocalDate.parse(it) >= mondayOf(oldest) }
        )
    }

    private fun put(day: LocalDate, meals: List<PlannedMeal>): WeekPlan =
        copy(days = if (meals.isEmpty()) days - day.toString() else days + (day.toString() to meals))

    companion object {
        const val DEFAULT_SERVINGS = 4
        const val MAX_SERVINGS = 100
        private const val KEEP_WEEKS = 4L

        fun mondayOf(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        fun weekDays(monday: LocalDate): List<LocalDate> = (0L..6L).map(monday::plusDays)
    }
}
