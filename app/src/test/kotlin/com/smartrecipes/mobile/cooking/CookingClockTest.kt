package com.smartrecipes.mobile.cooking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Minuteurs de cuisine (design §12.2) : temps absolu, pause, +1 min, plusieurs en parallèle. */
class CookingClockTest {

    private val t0 = 1_000_000L

    private fun timer(step: Int = 0, seconds: Int = 600, at: Long = t0) =
        KitchenTimer.start("r1", "Sauce", step, seconds, at)

    @Test
    fun `minutes et secondes sur deux chiffres, heures au-dela`() {
        assertEquals("14:32", TimerMath.formatClock(14 * 60 + 32))
        assertEquals("00:00", TimerMath.formatClock(0))
        assertEquals("1:05:00", TimerMath.formatClock(65 * 60))
    }

    @Test
    fun `decompte en temps absolu, independant des tics`() {
        val t = timer(seconds = 600)
        assertEquals(600, t.remainingSeconds(t0))
        assertEquals(300, t.remainingSeconds(t0 + 300_000))
        assertEquals(1, t.remainingSeconds(t0 + 599_001), "seconde entamée arrondie au-dessus")
        assertTrue(t.finished(t0 + 600_000))
        assertEquals(0, t.remainingSeconds(t0 + 900_000))
        assertEquals(0.5f, t.progress(t0 + 300_000))
    }

    @Test
    fun `pause puis reprise conservent le temps restant`() {
        val paused = TimerMath.toggle(timer(seconds = 600), t0 + 100_000)
        assertFalse(paused.running)
        assertEquals(500, paused.remainingSeconds(t0 + 999_999), "le temps ne passe pas en pause")
        val resumed = TimerMath.toggle(paused, t0 + 200_000)
        assertEquals(500, resumed.remainingSeconds(t0 + 200_000))
        assertEquals(400, resumed.remainingSeconds(t0 + 300_000))
    }

    @Test
    fun `un minuteur termine ne repart pas, +1 min le relance`() {
        val done = timer(seconds = 60)
        val end = t0 + 60_000
        assertEquals(done, TimerMath.toggle(done, end))
        val extended = TimerMath.addMinute(done, end)
        assertTrue(extended.running)
        assertEquals(60, extended.remainingSeconds(end))
        assertFalse(extended.finished(end))
    }

    @Test
    fun `+1 min en pause reste en pause`() {
        val paused = TimerMath.toggle(timer(seconds = 120), t0 + 20_000)
        val extended = TimerMath.addMinute(paused, t0 + 30_000)
        assertFalse(extended.running)
        assertEquals(160, extended.remainingSeconds(t0 + 90_000))
    }

    @Test
    fun `le plus urgent est le termine, puis le plus proche de la fin`() {
        val long = timer(step = 0, seconds = 900)
        val short = timer(step = 1, seconds = 120)
        val now = t0 + 60_000
        assertEquals(short.id, KitchenState(timers = listOf(long, short), now = now).mostUrgent?.id)
        val finished = timer(step = 2, seconds = 30)
        assertEquals(finished.id, KitchenState(timers = listOf(long, short, finished), now = now).mostUrgent?.id)
        assertNull(KitchenState().mostUrgent)
    }

    @Test
    fun `mini-barre visible si quelque chose cuit et le panneau est replie`() {
        val session = CookingSession("r1", "Sauce", stepIndex = 2, stepCount = 6, servings = 4)
        assertFalse(KitchenState().showMiniBar)
        assertTrue(KitchenState(session = session).showMiniBar)
        assertFalse(KitchenState(session = session, panelOpen = true).showMiniBar)
        assertTrue(KitchenState(timers = listOf(timer())).showMiniBar, "minuteur restant après la fin de la cuisine")
        assertEquals(timer(step = 3).id, KitchenState(timers = listOf(timer(step = 3))).timerFor("r1", 3)?.id)
    }
}
