package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** « Proposer ma semaine » : jours vides remplis depuis la bibliothèque, sans IA. */
class WeekPlannerTest {

    private val now = Instant.parse("2026-12-07T10:00:00Z")
    private val monday = LocalDate.of(2026, 12, 7)
    private val week = (0L..6L).map(monday::plusDays)

    private fun recipe(
        title: String,
        tags: List<String> = emptyList(),
        ingredients: List<String> = listOf("sel"),
        minutes: Int? = null
    ) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
        origin = Origin.CREATED, forkedFromId = null, sourceUrl = null, sourceName = null, title = title,
        description = null, servings = 4, prepTimeMin = null, cookTimeMin = null, totalTimeMin = minutes,
        difficulty = Difficulty.EASY, cuisine = null, imagePath = null, thumbPath = null, tags = tags,
        dietFlags = emptySet(), language = "fr",
        ingredients = ingredients.mapIndexed { i, n ->
            Ingredient(UUID.randomUUID(), i, null, 1.0, null, null, n, null, null)
        },
        steps = listOf(Step(UUID.randomUUID(), 0, "Cuire.", null)),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private fun favorite(recipe: Recipe) = UserRecipeState(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), recipeId = recipe.id, isFavorite = true,
        personalRating = null, personalNotes = null, lastCookedAt = null, cookingActive = false, cookingStep = null,
        cookingServings = null, checkedIngredientIds = emptyList(), updatedAt = now
    )

    private fun plan(
        library: List<Recipe>,
        states: List<UserRecipeState> = emptyList(),
        fridge: List<String> = emptyList(),
        household: Set<DietFlag> = emptySet(),
        days: List<LocalDate> = week
    ) = WeekPlanner.propose(library, states, fridge, household, days, { null }, now, monday)

    @Test
    fun `chaque jour vide recoit un plat different`() {
        val library = (1..10).map { recipe("Plat $it") }
        val result = plan(library)
        assertEquals(week, result.keys.toList())
        assertEquals(7, result.values.map { it.id }.toSet().size)
    }

    @Test
    fun `desserts, sauces et regimes contredits ecartes`() {
        val gateau = recipe("Gâteau", tags = listOf("dessert"))
        val quiche = recipe("Quiche lorraine", ingredients = listOf("200 g de lardons"))
        val curry = recipe("Curry de légumes", ingredients = listOf("pois chiches"))
        val result = plan(listOf(gateau, quiche, curry), household = setOf(DietFlag.PORK_FREE))
        assertEquals(listOf("Curry de légumes"), result.values.map { it.title })
    }

    @Test
    fun `favoris et frigo passent devant`() {
        val plain = (1..5).map { recipe("Plat $it") }
        val loved = recipe("Lasagnes")
        val fromFridge = recipe("Omelette", ingredients = listOf("œufs", "fromage"))
        val result =
            plan(
                plain + loved + fromFridge,
                listOf(favorite(loved)),
                fridge = listOf("œufs", "fromage"),
                days = week.take(2)
            )
        assertEquals(setOf("Lasagnes", "Omelette"), result.values.map { it.title }.toSet())
    }

    @Test
    fun `pas deux fois le meme ingredient principal de suite`() {
        val chicken = (1..3).map { recipe("Poulet $it", tags = listOf("poulet")) }
        val fish = recipe("Saumon", tags = listOf("poisson"))
        val result = plan(chicken + fish, chicken.map(::favorite), days = week.take(2))
        val tags = result.values.map { it.tags.first() }
        assertTrue("poisson" in tags)
        assertFalse(tags[0] == tags[1])
    }

    @Test
    fun `plat de fete ecarte, plat long garde pour le week-end, copies une seule fois`() {
        val noel = recipe("Assiette de Noël", tags = listOf("plat", "fête"))
        val stew = recipe("Bourguignon", tags = listOf("plat"), minutes = 140)
        val curries = (1..3).map { recipe("Curry", tags = listOf("plat")) }
        val result = plan(curries + noel + stew)
        assertEquals(setOf("Curry", "Bourguignon"), result.values.map { it.title }.toSet())
        assertEquals(2, result.size)
        assertTrue(result.entries.single { it.value.id == stew.id }.key >= monday.plusDays(4))
    }

    @Test
    fun `choix de l IA garde s il convient, les regles completent`() {
        val dishes = (1..4).map { recipe("Plat $it") }
        val stew = recipe("Bourguignon", tags = listOf("plat"), minutes = 140)
        val days = week.take(3)
        val chosen = mapOf(days[0] to stew.id, days[1] to dishes[2].id)
        val result = WeekPlanner.propose(
            dishes + stew, emptyList(), emptyList(), emptySet(), days, { null }, now, monday, chosen, listOf("plat 1")
        )
        assertEquals(days, result.keys.toList())
        assertEquals(dishes[2].id, result[days[1]]?.id)
        assertEquals(setOf("Plat 2", "Plat 3", "Plat 4"), result.values.map { it.title }.toSet())
        val candidates = WeekPlanner.candidates(
            library = dishes + stew,
            states = emptyList(),
            fridge = emptyList(),
            household = emptySet(),
            emptyDays = days,
            now = now,
            today = monday,
            planned = listOf("plat 1")
        )
        assertEquals(setOf("Plat 2", "Plat 3", "Plat 4"), candidates.map { it.title }.toSet())
    }

    @Test
    fun `bibliotheque vide, rien a proposer`() {
        assertTrue(plan(emptyList()).isEmpty())
    }
}
