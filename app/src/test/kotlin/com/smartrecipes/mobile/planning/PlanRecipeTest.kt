package com.smartrecipes.mobile.planning

import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.library.LibrarySortOrder
import com.smartrecipes.mobile.ui.components.PickerLibrary
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Recette ajoutée au planning depuis sa fiche, et menu de choix des recettes du planning. */
class PlanRecipeTest {

    private val today = LocalDate.of(2027, 1, 1)

    private fun recipe(id: Long, title: String, tags: List<String>, minutes: Int, updated: Long) =
        detailRecipe(tags).copy(
            id = UUID(1, id),
            title = title,
            prepTimeMin = minutes,
            cookTimeMin = null,
            updatedAt = Instant.ofEpochSecond(updated)
        )

    private val tarte = recipe(1, "Tarte aux pommes", listOf("dessert", "four"), 50, 1)
    private val curry = recipe(2, "Curry de pois chiches", listOf("végétarien", "rapide"), 25, 2)
    private val crepes = recipe(3, "Crêpes", listOf("dessert", "rapide"), 15, 3)

    @Test
    fun `quatorze jours, le repas de la recette et les autres repas`() {
        val plan = WeekPlan().add(today, tarte, servings = 6).add(today, curry).add(today.plusDays(20), tarte)
        val days = planDayChoices(plan, tarte.id.toString(), today)
        assertEquals(14, days.size)
        assertEquals(6, days.first().meal?.servings)
        assertEquals(listOf("Curry de pois chiches"), days.first().others)
        assertNull(days[1].meal)
        assertEquals(1, days.count { it.meal != null })
    }

    @Test
    fun `retirer la recette un jour garde les autres repas`() {
        val plan = WeekPlan().add(today, tarte).add(today, curry).add(today, tarte).add(today.plusDays(1), tarte)
        val after = plan.removeRecipe(today, tarte.id.toString())
        assertEquals(listOf(curry.id.toString()), after.meals(today).map { it.recipeId })
        assertEquals(1, after.meals(today.plusDays(1)).size)
    }

    @Test
    fun `menu de choix, recherche sans accents, etiquettes et tri`() {
        val library = PickerLibrary(listOf(tarte, curry, crepes))
        fun titles(query: String = "", tags: Set<String> = emptySet(), sort: LibrarySortOrder) =
            library.find(query, tags, sort).map { it.title }

        assertEquals(listOf("dessert", "rapide", "four", "végétarien"), library.tags)
        assertEquals(listOf("Crêpes"), titles("crepes", sort = LibrarySortOrder.RECENT))
        assertEquals(
            listOf("Crêpes", "Tarte aux pommes"),
            titles(tags = setOf("dessert"), sort = LibrarySortOrder.FASTEST)
        )
        assertEquals(listOf("Crêpes"), titles(tags = setOf("dessert", "rapide"), sort = LibrarySortOrder.RECENT))
        assertEquals(
            listOf("Crêpes", "Curry de pois chiches", "Tarte aux pommes"),
            titles(sort = LibrarySortOrder.ALPHABETICAL)
        )
    }
}
