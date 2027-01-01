package com.smartrecipes.mobile.widget

import com.smartrecipes.mobile.library.TonightIdea
import com.smartrecipes.mobile.library.TonightList
import com.smartrecipes.mobile.planning.WeekPlan
import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Widget « Ce soir » : repas prévu, sinon idée ; premiers articles à acheter, par rayon. */
class TonightContentTest {

    private val today = LocalDate.of(2026, 12, 7)
    private val now = Instant.parse("2026-12-07T17:00:00Z")

    @Test
    fun `repas prevu aujourd hui d abord`() {
        val curry = recipe("Curry", cooked = 3)
        val plan = WeekPlan().add(today, curry)
        val content = TonightContent.of(plan, today, listOf(curry), ideas(recipe("Dahl")), emptyList())
        assertEquals("Curry", content.mealTitle)
        assertEquals(curry.id.toString(), content.mealRecipeId)
        assertFalse(content.isIdea)
    }

    @Test
    fun `rien de prevu, une idee de la bibliotheque, ou rien`() {
        val saved = recipe("Risotto")
        val idea = TonightContent.of(WeekPlan(), today, listOf(saved), ideas(saved), emptyList())
        assertEquals("Risotto", idea.mealTitle)
        assertTrue(idea.isIdea)
        assertNull(TonightContent.of(WeekPlan(), today, emptyList(), emptyList(), emptyList()).mealTitle)
    }

    @Test
    fun `articles a acheter par rayon, coches exclus, quatre au plus`() {
        val items = listOf(
            item("lait", Aisle.DAIRY),
            item("farine", Aisle.GROCERY, 500.0, UnitCode.G),
            item("tomates", Aisle.PRODUCE),
            item("beurre", Aisle.DAIRY, checked = true),
            item("riz", Aisle.GROCERY),
            item("sel", Aisle.SPICES)
        )
        val content = TonightContent.of(WeekPlan(), today, emptyList(), emptyList(), items)
        assertEquals(5, content.toBuy)
        assertEquals(listOf("tomates", "lait", "500 g farine", "riz"), content.items)
    }

    private fun ideas(vararg library: Recipe): List<TonightIdea> =
        TonightList.of(null, null, library.toList(), emptyList(), emptySet(), now, today)

    private fun recipe(title: String, cooked: Int = 0) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = listOf(Ingredient(UUID.randomUUID(), 0, null, 1.0, null, null, "sel", null, null)),
        steps = emptyList(), cookedCount = cooked,
        createdAt = now.minus(Duration.ofDays(30)), updatedAt = now
    )

    private fun item(
        name: String,
        aisle: Aisle,
        quantity: Double? = null,
        unit: UnitCode? = null,
        checked: Boolean = false
    ) = ShoppingItem(
        id = UUID.randomUUID(), listId = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name,
        normalizedName = name, quantity = quantity, unit = unit, aisle = aisle, isChecked = checked,
        isManual = true, inPantry = false, note = null, sourceRecipeIds = emptyList(),
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
