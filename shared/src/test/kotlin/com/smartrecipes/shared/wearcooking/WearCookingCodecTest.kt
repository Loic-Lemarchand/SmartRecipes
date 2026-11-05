package com.smartrecipes.shared.wearcooking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Contrat téléphone ↔ montre du mode cuisine. */
class WearCookingCodecTest {

    private val state = WearCookingState(
        active = true,
        recipeId = "r1",
        title = "Crêpes",
        stepIndex = 1,
        stepCount = 3,
        stepText = "Cuire 2 min par crêpe",
        stepTimerSeconds = 120,
        stepIngredients = listOf("50 g beurre"),
        timers = listOf(WearTimer("t1", "Étape 2", 1, 120, endsAtMillis = 10_000L)),
        publishedAt = 42L
    )

    @Test
    fun `etat et commande aller-retour`() {
        assertEquals(state, WearCookingCodec.decodeState(WearCookingCodec.encodeState(state)))
        val command = WearCookingCommand(WearCookingCommand.Action.ADD_MINUTE, "t1")
        assertEquals(command, WearCookingCodec.decodeCommand(WearCookingCodec.encodeCommand(command)))
    }

    @Test
    fun `message illisible ignore`() {
        assertNull(WearCookingCodec.decodeState("pas du json".toByteArray()))
        assertNull(WearCookingCodec.decodeCommand("""{"action":"DANSER"}""".toByteArray()))
        assertNull(WearCookingCodec.decodeState(null))
    }

    @Test
    fun `meme contenu a un autre instant, pas de republication`() {
        assertTrue(state.sameAs(state.copy(publishedAt = 99L)))
        assertFalse(state.sameAs(state.copy(stepIndex = 2)))
        assertFalse(state.sameAs(null))
    }

    @Test
    fun `decompte de la montre en temps absolu`() {
        val running = WearTimer("t", "Étape 1", 0, 120, endsAtMillis = 100_000L)
        assertEquals(60, running.remainingSeconds(40_000L))
        assertEquals(1, running.remainingSeconds(99_500L), "seconde entamée")
        assertEquals(0, running.remainingSeconds(200_000L))
        assertEquals(45, WearTimer("p", "Étape 1", 0, 120, pausedRemainingSeconds = 45).remainingSeconds(0L))
    }
}
