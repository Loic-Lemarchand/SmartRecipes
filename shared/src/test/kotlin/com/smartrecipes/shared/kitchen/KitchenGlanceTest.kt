package com.smartrecipes.shared.kitchen

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Tuile et complication de la montre : recette, étape et minuteur le plus urgent. */
class KitchenGlanceTest {

    private val now = 1_000_000L

    @Test
    fun `rien ne cuit, rien a montrer`() {
        assertNull(KitchenGlance.of(KitchenState(), now))
    }

    @Test
    fun `recette en cours et minuteur qui tourne`() {
        val state = KitchenState(
            session = CookingSession("r1", "Curry", stepIndex = 2, stepCount = 6, servings = 4),
            timers = listOf(KitchenTimer.start("r1", "Curry", 2, seconds = 600, now = now))
        )
        val glance = KitchenGlance.of(state, now + 60_000)!!
        assertEquals("Curry", glance.title)
        assertEquals(3, glance.step)
        assertEquals(6, glance.stepCount)
        assertEquals(now + 600_000, glance.timerEndsAtMillis)
        assertNull(glance.timerRemainingSeconds)
    }

    @Test
    fun `minuteur seul qui a sonne`() {
        val state = KitchenState(timers = listOf(KitchenTimer.start("r1", "Riz", 0, seconds = 60, now = now)))
        val glance = KitchenGlance.of(state, now + 120_000)!!
        assertEquals("Riz", glance.title)
        assertTrue(glance.timerFinished)
        assertEquals(0, glance.timerRemainingSeconds)
        assertNull(glance.timerEndsAtMillis)
    }
}
