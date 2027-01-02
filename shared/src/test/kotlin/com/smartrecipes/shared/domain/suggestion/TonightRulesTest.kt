package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.DietFlag
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Ce qui convient à ce soir (mêmes cas que `web/shared/library_test.ts`). */
class TonightRulesTest {

    private val monday = LocalDate.of(2026, 12, 7)
    private val friday = LocalDate.of(2027, 1, 15)
    private val july = LocalDate.of(2026, 7, 6)

    @Test
    fun `repas de fete seulement les soirs de fete`() {
        assertFalse(suits("Assiette de Noël aux Saint-Jacques", listOf("plat", "poisson"), 60, friday))
        assertFalse(suits("Canard aux épices", listOf("plat", "canard", "fête"), 60, friday))
        assertTrue(suits("Canard aux épices", listOf("plat", "fête"), 300, LocalDate.of(2026, 12, 24)))
        assertFalse(suits("Canard aux épices", listOf("plat", "fête"), 60, LocalDate.of(2027, 1, 1)))
        assertTrue(suits("Noélie", listOf("plat"), 60, friday))
    }

    @Test
    fun `un plat ou une soupe, pas un dessert ni une sauce`() {
        for (tag in listOf("dessert", "goûter", "sauce", "boisson", "petit-déjeuner", "entrée")) {
            assertFalse(suits("Recette", listOf(tag, "rapide"), 20, monday), tag)
        }
        assertTrue(suits("Canard à l'orange", listOf("plat", "sauce"), 60, monday))
        assertTrue(suits("Velouté", listOf("soupe"), null, monday))
        assertFalse(suits("Cookies XXL", emptyList(), 30, monday))
    }

    @Test
    fun `de saison`() {
        assertFalse(suits("Tomates farcies", listOf("plat", "été"), 50, monday))
        assertTrue(suits("Tomates farcies", listOf("plat", "été"), 50, july))
        assertFalse(suits("Croziflette", listOf("plat", "hiver"), 50, july))
    }

    @Test
    fun `faisable dans la soiree, plus long le week-end`() {
        val saturday = LocalDate.of(2026, 12, 12)
        assertFalse(suits("Rôti", listOf("plat"), 120, monday))
        assertTrue(suits("Rôti", listOf("plat"), 120, saturday))
        assertFalse(suits("Effiloché", listOf("plat"), 280, saturday))
    }

    @Test
    fun `regimes garantis par les etiquettes`() {
        assertTrue(TonightRules.tagsGuarantee(listOf("végan"), setOf(DietFlag.LACTOSE_FREE, DietFlag.PORK_FREE)))
        assertFalse(TonightRules.tagsGuarantee(listOf("végan"), setOf(DietFlag.NUT_FREE)))
        assertEquals(true, TonightRules.tagsGuarantee(emptyList(), emptySet()))
    }

    private fun suits(title: String, tags: List<String>, minutes: Int?, date: LocalDate) =
        TonightRules.suits(title, tags, minutes, date)
}
