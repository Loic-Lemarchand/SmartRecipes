package com.smartrecipes.mobile.premium

import com.smartrecipes.mobile.premium.PremiumPlans.Offer
import com.smartrecipes.mobile.premium.PremiumPlans.Period
import com.smartrecipes.mobile.premium.PremiumPlans.Phase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Formules « Faitout Premium » lues dans la réponse de Google Play (offre-payante.md). */
class PremiumPlansTest {

    private val monthly = Phase(2_990_000, "2,99 €", "P1M")
    private val yearly = Phase(24_990_000, "24,99 €", "P1Y")
    private val trial = Phase(0, "Gratuit", "P7D")

    @Test
    fun `une formule par periode, mensuelle puis annuelle`() {
        val plans = PremiumPlans.plans(
            listOf(
                Offer(PremiumPlans.YEARLY, null, "t-an", listOf(yearly)),
                Offer(PremiumPlans.MONTHLY, null, "t-mois", listOf(monthly)),
                Offer("ancienne-formule", null, "t-x", listOf(monthly))
            )
        )
        assertEquals(listOf(Period.MONTHLY, Period.YEARLY), plans.map { it.period })
        assertEquals("2,99 €", plans[0].price)
        assertEquals("t-an", plans[1].offerToken)
        assertNull(plans[0].freeTrialDays)
    }

    @Test
    fun `l'offre avec essai gratuit passe avant l'offre de base`() {
        val plans = PremiumPlans.plans(
            listOf(
                Offer(PremiumPlans.MONTHLY, null, "base", listOf(monthly)),
                Offer(PremiumPlans.MONTHLY, "essai-7j", "essai", listOf(trial, monthly))
            )
        )
        assertEquals("essai", plans.single().offerToken)
        assertEquals(7, plans.single().freeTrialDays)
        assertEquals("2,99 €", plans.single().price)
    }

    @Test
    fun `formule sans prix ignoree`() {
        assertTrue(PremiumPlans.plans(listOf(Offer(PremiumPlans.MONTHLY, null, "t", emptyList()))).isEmpty())
    }

    @Test
    fun `economie de l'annuel par rapport a douze mois`() {
        val plans = PremiumPlans.plans(
            listOf(
                Offer(PremiumPlans.MONTHLY, null, "m", listOf(monthly)),
                Offer(PremiumPlans.YEARLY, null, "a", listOf(yearly))
            )
        )
        // 12 × 2,99 = 35,88 ; 24,99 → 30 % d'économie.
        assertEquals(30, PremiumPlans.yearlySavingPercent(plans))
        assertNull(PremiumPlans.yearlySavingPercent(plans.take(1)))
    }

    @Test
    fun `durees ISO 8601`() {
        assertEquals(7, PremiumPlans.periodDays("P7D"))
        assertEquals(14, PremiumPlans.periodDays("P2W"))
        assertEquals(30, PremiumPlans.periodDays("P1M"))
        assertEquals(365, PremiumPlans.periodDays("P1Y"))
        assertNull(PremiumPlans.periodDays("P0D"))
        assertNull(PremiumPlans.periodDays("7 jours"))
    }

    @Test
    fun `identifiant de compte obfusque identique a celui du serveur`() {
        // Valeur calculée hors de l'application (SHA-256 hexadécimal), comme verify-purchase/play.ts.
        assertEquals(
            "bd7662a5eeb41614e720d477abfcb2272e19a8a70a93b7e3bc8560d44ad326e9",
            PremiumPlans.obfuscatedAccountId("11111111-1111-4111-8111-111111111111")
        )
    }
}
