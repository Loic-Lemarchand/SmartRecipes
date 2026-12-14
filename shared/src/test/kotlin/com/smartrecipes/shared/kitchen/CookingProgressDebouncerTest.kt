package com.smartrecipes.shared.kitchen

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CookingProgressDebouncerTest {

    @Test
    fun `des changements rapides ne declenchent qu'une ecriture avec la derniere valeur`() = runTest {
        val flushed = mutableListOf<Int>()
        val debouncer = CookingProgressDebouncer(
            scope = this,
            debounceMillis = 2_000L,
            onFlush = { flushed.add(it) }
        )

        debouncer.onStep(1)
        advanceTimeBy(500)
        debouncer.onStep(2)
        advanceTimeBy(500)
        debouncer.onStep(3)
        runCurrent()
        // Avant la fin du délai : aucune écriture.
        assertEquals(emptyList<Int>(), flushed)

        advanceTimeBy(2_000)
        runCurrent()
        // Une seule écriture, avec la dernière étape.
        assertEquals(listOf(3), flushed)
    }

    @Test
    fun `flushNow ecrit immediatement la valeur en attente`() = runTest {
        val flushed = mutableListOf<Int>()
        val debouncer = CookingProgressDebouncer(scope = this, debounceMillis = 2_000L, onFlush = { flushed.add(it) })

        debouncer.onStep(5)
        debouncer.flushNow()
        assertEquals(listOf(5), flushed)
    }
}
