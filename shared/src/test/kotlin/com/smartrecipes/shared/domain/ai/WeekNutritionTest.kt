package com.smartrecipes.shared.domain.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Nutrition de la semaine : somme par personne, répartition de l'énergie, repères. */
class WeekNutritionTest {

    private fun estimate(kcal: Int, protein: Int, carbs: Int, fat: Int) =
        NutritionEstimate(4, kcal, protein, carbs, fat, fiberG = 5, confidence = 0.8, note = null)

    @Test
    fun `somme par personne et part de l energie`() {
        val week = WeekNutrition.of(listOf(estimate(600, 30, 60, 25), estimate(500, 20, 70, 15), null))!!
        assertEquals(2, week.counted)
        assertEquals(3, week.planned)
        assertFalse(week.complete)
        assertEquals(1100, week.kcal)
        // Énergie : protéines 50×4 = 200, glucides 130×4 = 520, lipides 40×9 = 360 → 1 080.
        assertEquals(19, week.proteinPct)
        assertEquals(48, week.carbsPct)
        assertEquals(33, week.fatPct)
        assertEquals(WeekNutrition.Status.OK, week.proteinStatus())
        assertEquals(WeekNutrition.Status.LOW, week.fatStatus())
        assertEquals(10, week.fiberG)
    }

    @Test
    fun `rien de connu, rien a montrer`() {
        assertNull(WeekNutrition.of(listOf(null, null)))
        assertNull(WeekNutrition.of(emptyList()))
    }
}
