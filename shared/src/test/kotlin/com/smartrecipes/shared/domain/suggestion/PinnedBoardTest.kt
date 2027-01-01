package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Tableau des recettes épinglées. */
class PinnedBoardTest {

    private val now = Instant.parse("2027-01-01T18:00:00Z")

    private fun recipe(title: String) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
        origin = Origin.CREATED, forkedFromId = null, sourceUrl = null, sourceName = null, title = title,
        description = null, servings = 4, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null,
        difficulty = null, cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = emptyList(), steps = emptyList(),
        cookedCount = 0, createdAt = now, updatedAt = now
    )

    private fun state(recipeId: UUID, pinnedAt: Instant?) = UserRecipeState(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), recipeId = recipeId, isFavorite = true,
        personalRating = null, personalNotes = null, lastCookedAt = null, cookingActive = false,
        cookingStep = null, cookingServings = null, checkedIngredientIds = emptyList(), updatedAt = now,
        pinnedAt = pinnedAt
    )

    @Test
    fun `seules les recettes epinglees, la derniere epinglee d'abord`() {
        val (soup, tart, curry) = listOf("Soupe", "Tarte", "Curry").map(::recipe)
        val bread = recipe("Pain")
        val states = listOf(
            state(soup.id, now.minusSeconds(60)),
            state(tart.id, null),
            state(curry.id, now),
            // Recette supprimée ou pas encore reçue : ignorée.
            state(UUID.randomUUID(), now)
        )
        assertEquals(listOf(curry, soup), PinnedBoard.of(listOf(soup, tart, curry, bread), states))
    }
}
