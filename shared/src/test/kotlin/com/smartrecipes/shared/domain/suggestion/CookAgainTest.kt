package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** « Ce soir ? » : recettes à refaire et recettes jamais cuisinées, tirées de la bibliothèque. */
class CookAgainTest {

    private val now = Instant.parse("2026-12-07T18:00:00Z")
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `une recette faite recemment n est pas reproposee, une faite il y a un mois oui`() {
        val recent = recipe("Pâtes", cooked = 3)
        val old = recipe("Curry", cooked = 2)
        val result = CookAgain.suggest(
            listOf(recent, old),
            listOf(state(recent, cookedDaysAgo = 3), state(old, cookedDaysAgo = 30)),
            now,
            today
        )
        assertEquals(listOf("Curry"), result.map { it.recipe.title })
        assertEquals(30L, result.single().daysSinceCooked)
        assertEquals(CookAgainReason.AGAIN, result.single().reason)
    }

    @Test
    fun `favoris et bonnes notes passent devant`() {
        val plain = recipe("Soupe", cooked = 5)
        val liked = recipe("Lasagnes", cooked = 1)
        val favorite = recipe("Tarte", cooked = 1)
        val result = CookAgain.suggest(
            listOf(plain, liked, favorite),
            listOf(
                state(plain, cookedDaysAgo = 60),
                state(liked, cookedDaysAgo = 20, rating = 5),
                state(favorite, cookedDaysAgo = 20, favorite = true)
            ),
            now,
            today
        )
        assertEquals(listOf("Tarte", "Lasagnes", "Soupe"), result.map { it.recipe.title })
        assertEquals(CookAgainReason.FAVORITE, result[0].reason)
        assertEquals(CookAgainReason.LIKED, result[1].reason)
    }

    @Test
    fun `jamais cuisinee proposee apres une semaine, pas avant`() {
        val saved = recipe("Risotto", savedDaysAgo = 10)
        val justSaved = recipe("Gratin", savedDaysAgo = 2)
        val result = CookAgain.suggest(listOf(saved, justSaved), emptyList(), now, today)
        assertEquals(listOf("Risotto"), result.map { it.recipe.title })
        assertEquals(CookAgainReason.NEVER_COOKED, result.single().reason)
    }

    @Test
    fun `au plus deux jamais cuisinees quand il y a assez de recettes a refaire`() {
        val cooked = (1..8).map { recipe("Faite $it", cooked = 1) }
        val never = (1..5).map { recipe("Jamais $it", savedDaysAgo = 30) }
        val result = CookAgain.suggest(
            cooked + never,
            cooked.map { state(it, cookedDaysAgo = 40) },
            now,
            today,
            limit = 6
        )
        assertEquals(6, result.size)
        assertEquals(2, result.count { it.reason == CookAgainReason.NEVER_COOKED })
    }

    @Test
    fun `peu de recettes a refaire, les jamais cuisinees completent`() {
        val cooked = recipe("Curry", cooked = 1)
        val never = (1..5).map { recipe("Jamais $it", savedDaysAgo = 30) }
        val result = CookAgain.suggest(listOf(cooked) + never, listOf(state(cooked, cookedDaysAgo = 40)), now, today)
        assertEquals(6, result.size)
        assertEquals("Curry", result.first().recipe.title)
    }

    @Test
    fun `meme jour meme ordre, recette vide ignoree`() {
        val list = (1..10).map { recipe("Recette $it", cooked = 1) }
        val states = list.map { state(it, cookedDaysAgo = 30) }
        assertEquals(
            CookAgain.suggest(list, states, now, today),
            CookAgain.suggest(list, states, now.plusSeconds(3600), today)
        )
        val empty = recipe("Vide", cooked = 1).copy(ingredients = emptyList())
        assertTrue(CookAgain.suggest(listOf(empty), listOf(state(empty, cookedDaysAgo = 30)), now, today).isEmpty())
    }

    @Test
    fun `copies d un plat une seule fois, meme celles d un plat fait recemment`() {
        val done = recipe("Curry", cooked = 1)
        val all = listOf(done, recipe("curry"), recipe("Risotto"), recipe("Risotto"))
        val result = CookAgain.suggest(all, listOf(state(done, cookedDaysAgo = 3)), now, today)
        assertEquals(listOf("Risotto"), result.map { it.recipe.title })
    }

    @Test
    fun `ingredient principal varie, regimes du foyer respectes`() {
        val pasta = (1..4).map { recipe("Pâtes $it", cooked = 3).copy(tags = listOf("plat", "pâtes")) }
        val fish = recipe("Cabillaud", cooked = 1).copy(tags = listOf("plat", "poisson"))
        val all = pasta + fish
        val states = all.map { state(it, cookedDaysAgo = 40) }
        assertTrue(CookAgain.suggest(all, states, now, today, limit = 2).any { it.recipe == fish })
        val ham = recipe("Endives au jambon", cooked = 1)
            .copy(ingredients = listOf(Ingredient(UUID.randomUUID(), 0, null, 1.0, null, null, "jambon", null, null)))
        val none = CookAgain.suggest(
            listOf(ham),
            listOf(state(ham, cookedDaysAgo = 40)),
            now,
            today,
            household = setOf(DietFlag.PORK_FREE)
        )
        assertTrue(none.isEmpty())
    }

    @Test
    fun `dessert et repas de fete jamais proposes un soir ordinaire`() {
        val cookies = recipe("Cookies", cooked = 5).copy(tags = listOf("goûter"))
        val feast = recipe("Assiette de Noël", cooked = 1).copy(tags = listOf("plat", "fête"))
        val states = listOf(cookies, feast).map { state(it, cookedDaysAgo = 40, favorite = true) }
        assertTrue(CookAgain.suggest(listOf(cookies, feast), states, now, today).isEmpty())
        val eve = LocalDate.of(2026, 12, 24)
        assertEquals(listOf(feast), CookAgain.suggest(listOf(cookies, feast), states, now, eve).map { it.recipe })
    }

    private fun recipe(title: String, cooked: Int = 0, savedDaysAgo: Long = 100) = Recipe(
        id = UUID.randomUUID(), ownerId = OWNER, visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null,
        servings = 4, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(),
        language = "fr",
        ingredients = listOf(
            Ingredient(UUID.randomUUID(), 0, null, 1.0, null, null, "sel", null, null)
        ),
        steps = emptyList(), cookedCount = cooked,
        createdAt = now.minus(Duration.ofDays(savedDaysAgo)), updatedAt = now
    )

    private fun state(recipe: Recipe, cookedDaysAgo: Long?, favorite: Boolean = false, rating: Int? = null) =
        UserRecipeState(
            id = UUID.randomUUID(), ownerId = OWNER, recipeId = recipe.id, isFavorite = favorite,
            personalRating = rating, personalNotes = null,
            lastCookedAt = cookedDaysAgo?.let { now.minus(Duration.ofDays(it)) },
            cookingActive = false, cookingStep = null, cookingServings = null,
            checkedIngredientIds = emptyList(), updatedAt = now
        )

    private companion object {
        val OWNER: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    }
}
