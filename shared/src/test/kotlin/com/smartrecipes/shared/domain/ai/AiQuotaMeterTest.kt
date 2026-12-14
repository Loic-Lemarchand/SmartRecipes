package com.smartrecipes.shared.domain.ai

import java.time.Instant
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Limites gratuites visibles : quota du jour gardé sur l'appareil. */
class AiQuotaMeterTest {

    private var now = Instant.parse("2026-12-07T10:00:00Z")
    private val today = LocalDate.of(2026, 12, 7)

    private class MemoryStore : AiQuotaStore {
        var value: String? = null
        override fun load() = value
        override fun save(value: String) {
            this.value = value
        }
    }

    @Test
    fun `compte du serveur, puis appels des outils`() {
        val meter = AiQuotaMeter(clock = { now })
        assertNull(meter.state.value)
        meter.onCall()
        assertNull(meter.state.value, "rien de connu : rien à compter")
        meter.onCounted(used = 3, limit = 20)
        meter.onCall()
        assertEquals(16, meter.state.value!!.remaining(today))
    }

    @Test
    fun `nouveau jour UTC, quota entier`() {
        val meter = AiQuotaMeter(clock = { now })
        meter.onCounted(used = 20, limit = 20)
        assertEquals(0, meter.state.value!!.remaining(today))
        now = Instant.parse("2026-12-08T00:30:00Z")
        assertEquals(20, meter.state.value!!.remaining(meter.today()))
        meter.onCall()
        assertEquals(19, meter.state.value!!.remaining(meter.today()))
    }

    @Test
    fun `refus du serveur, plus rien aujourd hui`() {
        val meter = AiQuotaMeter(clock = { now })
        meter.onCounted(used = 4, limit = 5)
        meter.onExceeded()
        assertEquals(0, meter.state.value!!.remaining(today))
    }

    @Test
    fun `sans limite (administrateur), garde sur l appareil`() {
        val store = MemoryStore()
        val meter = AiQuotaMeter(store, clock = { now })
        meter.onCounted(used = 21, limit = 20)
        assertNull(meter.state.value!!.remaining(today))
        assertEquals(meter.state.value, AiQuotaMeter(store, clock = { now }).state.value)
        assertEquals(Instant.parse("2026-12-08T00:00:00Z"), AiQuotaMeter.resetsAt(now))
    }
}
