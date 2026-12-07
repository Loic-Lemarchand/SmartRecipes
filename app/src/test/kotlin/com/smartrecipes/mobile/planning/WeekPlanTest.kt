package com.smartrecipes.mobile.planning

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.shopping.PlanContribution
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Planning de la semaine : jours, personnes, liste de courses, conservation. */
class WeekPlanTest {

    private fun recipe(title: String, servings: Int? = 4) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null,
        servings = servings, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(),
        language = "fr", ingredients = emptyList(), steps = emptyList(), cookedCount = 0,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private val wednesday = LocalDate.of(2026, 11, 4)
    private val monday = LocalDate.of(2026, 11, 2)

    @Test
    fun `semaine du lundi au dimanche`() {
        assertEquals(monday, WeekPlan.mondayOf(wednesday))
        assertEquals(monday, WeekPlan.mondayOf(monday))
        assertEquals(LocalDate.of(2026, 11, 8), WeekPlan.weekDays(monday).last())
    }

    @Test
    fun `une recette prevue deux fois compte deux fois, personnes de chaque repas`() {
        val curry = recipe("Curry")
        val soupe = recipe("Soupe", servings = null)
        var plan = WeekPlan().add(monday, curry).add(wednesday, curry).add(wednesday, soupe)
        val soupMeal = plan.meals(wednesday).last()
        assertEquals(WeekPlan.DEFAULT_SERVINGS, soupMeal.servings, "sans personnes : 4 par défaut")
        plan = plan.setServings(wednesday, soupMeal.id, 2)
        val selections = plan.selections(monday, listOf(curry, soupe))
        assertEquals(listOf("Curry", "Curry", "Soupe"), selections.map { it.recipe.title })
        assertEquals(listOf(4, 4, 2), selections.map { it.servings })
        assertEquals(1, plan.setServings(wednesday, soupMeal.id, 0).meals(wednesday).last().servings, "1 au minimum")
    }

    @Test
    fun `recette supprimee ignoree, semaine suivante a part`() {
        val curry = recipe("Curry")
        val plan = WeekPlan().add(wednesday, curry).add(monday.plusWeeks(1), recipe("Autre"))
        assertTrue(plan.selections(monday, emptyList()).isEmpty())
        assertEquals(1, plan.selections(monday, listOf(curry)).size)
    }

    @Test
    fun `retrait, oubli des vieilles semaines et conservation en JSON`() {
        val curry = recipe("Curry")
        var plan = WeekPlan().add(wednesday, curry).add(wednesday.minusWeeks(6), curry)
        plan = plan.pruned(wednesday)
        assertEquals(setOf(wednesday.toString()), plan.days.keys)
        val restored = Json.decodeFromString(WeekPlan.serializer(), Json.encodeToString(WeekPlan.serializer(), plan))
        assertEquals(plan, restored)
        assertTrue(restored.remove(wednesday, restored.meals(wednesday).single().id).days.isEmpty())
    }

    @Test
    fun `liste qui suit le planning - contribution gardee par semaine et par liste, et en JSON`() {
        val curry = recipe("Curry")
        val list = UUID.randomUUID()
        val contribution = PlanContribution(mapOf("riz|MASS" to 300.0, "sel|NONE" to null), setOf(curry.id))
        var plan = WeekPlan().add(wednesday, curry)
        assertFalse(plan.followsShopping(monday))

        plan = plan.withShopping(monday, list, contribution).add(wednesday, curry)

        assertTrue(plan.followsShopping(monday))
        assertEquals(contribution, plan.contribution(monday, list))
        assertEquals(PlanContribution(), plan.contribution(monday, UUID.randomUUID()), "autre liste : rien")
        assertFalse(plan.followsShopping(monday.plusWeeks(1)))
        val restored = Json.decodeFromString(WeekPlan.serializer(), Json.encodeToString(WeekPlan.serializer(), plan))
        assertEquals(plan, restored)
        assertFalse(plan.pruned(wednesday.plusWeeks(6)).followsShopping(monday), "vieille semaine oubliée")
    }
}
