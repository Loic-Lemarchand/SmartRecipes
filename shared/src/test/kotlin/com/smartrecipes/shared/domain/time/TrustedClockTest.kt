package com.smartrecipes.shared.domain.time

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Tests de l'horloge strictement croissante (design §7.6). */
class TrustedClockTest {

    @Test
    fun `applique le decalage serveur`() {
        val clock = TrustedClock(wallClock = { 1_000 }, initialOffsetMillis = 500)
        assertEquals(1_500, clock.nowMillis())
    }

    @Test
    fun `strictement croissant meme si l'horloge recule`() {
        var wall = 10_000L
        val clock = TrustedClock(wallClock = { wall })
        val first = clock.nowMillis()
        wall = 9_000L // l'horloge système recule
        val second = clock.nowMillis()
        val third = clock.nowMillis()
        assertTrue(second > first, "second=$second first=$first")
        assertTrue(third > second, "third=$third second=$second")
    }

    @Test
    fun `avance d'au moins 1 ms a chaque appel sur horloge figee`() {
        val clock = TrustedClock(wallClock = { 5_000 })
        val a = clock.nowMillis()
        val b = clock.nowMillis()
        assertEquals(a + 1, b)
    }
}
