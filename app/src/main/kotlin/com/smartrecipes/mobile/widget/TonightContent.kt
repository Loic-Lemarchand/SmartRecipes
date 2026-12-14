package com.smartrecipes.mobile.widget

import com.smartrecipes.mobile.planning.WeekPlan
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.suggestion.CookAgain
import java.time.Instant
import java.time.LocalDate

/**
 * Ce que montre le widget « Ce soir » (2026-12-07) : le repas prévu aujourd'hui dans le planning,
 * sinon une idée tirée de la bibliothèque ([CookAgain]) ; et les premiers articles à acheter.
 */
data class TonightContent(
    val mealTitle: String?,
    val mealRecipeId: String?,
    /** Le repas est une idée (rien de prévu aujourd'hui). */
    val isIdea: Boolean,
    val toBuy: Int,
    val items: List<String>
) {
    companion object {
        const val MAX_ITEMS = 4

        fun of(
            plan: WeekPlan,
            today: LocalDate,
            library: List<Recipe>,
            states: List<UserRecipeState>,
            shopping: List<ShoppingItem>,
            now: Instant
        ): TonightContent {
            val byId = library.associateBy { it.id.toString() }
            val planned = plan.meals(today).firstNotNullOfOrNull { byId[it.recipeId] }
            val meal = planned ?: CookAgain.suggest(library, states, now, today, limit = 1).firstOrNull()?.recipe
            val toBuy = shopping
                .filter { !it.isChecked }
                .sortedWith(compareBy({ it.aisle.ordinal }, { it.name.lowercase() }))
            return TonightContent(
                mealTitle = meal?.title,
                mealRecipeId = meal?.id?.toString(),
                isIdea = planned == null && meal != null,
                toBuy = toBuy.size,
                items = toBuy.take(MAX_ITEMS).map { item ->
                    listOf(QuantityFormatter.format(item.quantity, item.unit, UnitSystem.METRIC), item.name)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                }
            )
        }
    }
}
