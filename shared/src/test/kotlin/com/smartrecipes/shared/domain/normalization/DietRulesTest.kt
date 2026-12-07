package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.DietFlag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Mêmes cas que `supabase/functions/_shared/diet.test.ts` : un régime contredit est retiré. */
class DietRulesTest {

    @Test
    fun `quiche aux lardons, pas sans porc ni vegetarienne`() {
        val quiche = listOf("200 g de lardons", "3 œufs", "20 cl de crème", "1 pâte brisée")
        assertEquals(
            setOf(DietFlag.NUT_FREE),
            DietRules.safeFlags(
                setOf(DietFlag.PORK_FREE, DietFlag.VEGETARIAN, DietFlag.NUT_FREE, DietFlag.GLUTEN_FREE),
                quiche
            )
        )
    }

    @Test
    fun `formes trompeuses ignorees - lait de coco, noix de muscade, farine de riz`() {
        assertFalse(DietRules.contradicts(DietFlag.LACTOSE_FREE, listOf("40 cl de lait de coco")))
        assertFalse(DietRules.contradicts(DietFlag.NUT_FREE, listOf("1 pincée de noix de muscade")))
        assertFalse(DietRules.contradicts(DietFlag.GLUTEN_FREE, listOf("100 g de farine de riz")))
        assertTrue(DietRules.contradicts(DietFlag.NUT_FREE, listOf("50 g de noix")))
        assertTrue(DietRules.contradicts(DietFlag.VEGAN, listOf("2 œufs")))
    }

    @Test
    fun `mot entier seulement`() {
        assertFalse(DietRules.contradicts(DietFlag.PORK_FREE, listOf("1 cuillère de sucre glace")))
        assertTrue(DietRules.contradicts(DietFlag.PORK_FREE, listOf("4 tranches de Jambon de Bayonne")))
    }
}
