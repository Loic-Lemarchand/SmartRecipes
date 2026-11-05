package com.smartrecipes.mobile.planning

import android.content.Context
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Un repas prévu : une recette et le nombre de personnes. */
@Serializable
data class PlannedMeal(val id: String, val recipeId: String, val servings: Int)

/** Planning des repas, par jour (date ISO « 2026-11-04 »). */
@Serializable
data class WeekPlan(val days: Map<String, List<PlannedMeal>> = emptyMap()) {

    fun meals(day: LocalDate): List<PlannedMeal> = days[day.toString()].orEmpty()

    fun add(day: LocalDate, recipe: Recipe, defaultServings: Int = DEFAULT_SERVINGS): WeekPlan {
        val meal = PlannedMeal(UUID.randomUUID().toString(), recipe.id.toString(), recipe.servings ?: defaultServings)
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

    /** Les jours passés de plus de 4 semaines sont oubliés. */
    fun pruned(today: LocalDate): WeekPlan {
        val oldest = today.minusWeeks(KEEP_WEEKS)
        return WeekPlan(days.filter { (day, meals) -> meals.isNotEmpty() && LocalDate.parse(day) >= oldest })
    }

    private fun put(day: LocalDate, meals: List<PlannedMeal>): WeekPlan =
        WeekPlan(if (meals.isEmpty()) days - day.toString() else days + (day.toString() to meals))

    companion object {
        const val DEFAULT_SERVINGS = 4
        const val MAX_SERVINGS = 100
        private const val KEEP_WEEKS = 4L

        fun mondayOf(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        fun weekDays(monday: LocalDate): List<LocalDate> = (0L..6L).map(monday::plusDays)
    }
}

/** Planning gardé sur l'appareil (JSON dans les préférences). */
@Singleton
class WeekPlanStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("planning", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _plan = MutableStateFlow(load().pruned(LocalDate.now()))
    val plan: StateFlow<WeekPlan> = _plan.asStateFlow()

    fun update(transform: (WeekPlan) -> WeekPlan) {
        val next = transform(_plan.value)
        _plan.value = next
        prefs.edit().putString(KEY, json.encodeToString(WeekPlan.serializer(), next)).apply()
    }

    private fun load(): WeekPlan = prefs.getString(KEY, null)
        ?.let { runCatching { json.decodeFromString(WeekPlan.serializer(), it) }.getOrNull() }
        ?: WeekPlan()

    private companion object {
        const val KEY = "plan"
    }
}
