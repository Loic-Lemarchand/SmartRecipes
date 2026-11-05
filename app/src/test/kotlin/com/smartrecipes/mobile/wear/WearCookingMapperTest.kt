package com.smartrecipes.mobile.wear

import com.smartrecipes.mobile.cooking.CookingSession
import com.smartrecipes.mobile.cooking.KitchenTimer
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.wearcooking.WearCookingState
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cuisine du téléphone → état affiché par la montre. */
class WearCookingMapperTest {

    private val recipe = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = "Crêpes", description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = listOf(
            Ingredient(UUID.randomUUID(), 0, null, 250.0, null, UnitCode.G, "farine", null, null),
            Ingredient(UUID.randomUUID(), 1, null, 50.0, null, UnitCode.G, "beurre", null, null)
        ),
        steps = listOf(
            Step(UUID.randomUUID(), 0, "Mélanger la farine et les œufs.", null),
            Step(UUID.randomUUID(), 1, "Faire fondre le beurre et cuire 2 min.", null)
        ),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `etape, ingredients de l etape a l echelle et minuteur detecte`() {
        val session = CookingSession(recipe.id.toString(), "Crêpes", stepIndex = 1, stepCount = 2, servings = 8)
        val state = WearCookingMapper.state(session, recipe, emptyList(), now = 5L)
        assertTrue(state.active)
        assertEquals("Faire fondre le beurre et cuire 2 min.", state.stepText)
        assertEquals(listOf("100 g beurre"), state.stepIngredients, "8 personnes au lieu de 4")
        assertEquals(120, state.stepTimerSeconds)
        assertEquals(2, state.stepCount)
    }

    @Test
    fun `sans cuisine - minuteurs restants seuls, sinon repos`() {
        assertEquals(WearCookingState.IDLE, WearCookingMapper.state(null, null, emptyList(), 0L))
        val timer = KitchenTimer.start(recipe.id.toString(), "Crêpes", 1, 120, 1_000L)
        val state = WearCookingMapper.state(null, null, listOf(timer), 0L)
        assertTrue(state.active)
        assertEquals(0, state.stepCount)
        assertEquals(timer.endsAtMillis, state.timers.single().endsAtMillis)
        assertFalse(state.timers.single().pausedRemainingSeconds != null)
    }
}
