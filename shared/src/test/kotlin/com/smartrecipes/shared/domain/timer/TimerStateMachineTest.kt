package com.smartrecipes.shared.domain.timer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Tests des transitions pures du minuteur (design §12.2). */
class TimerStateMachineTest {

    @Test
    fun `start met l'echeance a now plus duree`() {
        val snapshot = TimerStateMachine.start(durationMillis = 60_000, nowMillis = 1_000)
        assertEquals(TimerState.RUNNING, snapshot.state)
        assertEquals(61_000, snapshot.endsAtMillis)
    }

    @Test
    fun `pause fige le temps restant`() {
        val started = TimerStateMachine.start(60_000, nowMillis = 0)
        val paused = TimerStateMachine.pause(started, nowMillis = 20_000)
        assertEquals(TimerState.PAUSED, paused.state)
        assertEquals(40_000, paused.remainingMillis)
        assertEquals(null, paused.endsAtMillis)
    }

    @Test
    fun `resume recalcule l'echeance a partir du restant`() {
        val started = TimerStateMachine.start(60_000, nowMillis = 0)
        val paused = TimerStateMachine.pause(started, nowMillis = 20_000)
        val resumed = TimerStateMachine.resume(paused, nowMillis = 100_000)
        assertEquals(TimerState.RUNNING, resumed.state)
        assertEquals(140_000, resumed.endsAtMillis)
    }

    @Test
    fun `recover apres echeance passee marque finished`() {
        val started = TimerStateMachine.start(60_000, nowMillis = 0)
        val recovered = TimerStateMachine.recover(started, nowMillis = 120_000)
        assertEquals(TimerState.FINISHED, recovered.state)
    }

    @Test
    fun `recover avant echeance reste running`() {
        val started = TimerStateMachine.start(60_000, nowMillis = 0)
        val recovered = TimerStateMachine.recover(started, nowMillis = 30_000)
        assertEquals(TimerState.RUNNING, recovered.state)
        assertEquals(30_000, recovered.remainingMillis)
    }

    @Test
    fun `remaining nul une fois termine`() {
        val finished = TimerStateMachine.finish(TimerStateMachine.start(60_000, 0))
        assertEquals(0, TimerStateMachine.remaining(finished, nowMillis = 0))
    }
}
