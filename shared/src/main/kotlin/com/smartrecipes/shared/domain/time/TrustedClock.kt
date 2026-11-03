package com.smartrecipes.shared.domain.time

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

/**
 * Horloge de confiance (design §7.6). `updated_at` est posé par l'appareil : [TrustedClock]
 * corrige l'heure par le décalage serveur et garantit une suite strictement croissante
 * (`max(heure corrigée, dernier + 1 ms)`), condition du LWW.
 *
 * Le décalage et le dernier horodatage émis sont injectés pour rester purs et testables ;
 * la persistance (DataStore) et la médiane de l'en-tête HTTP `Date` sont câblées côté data.
 */
class TrustedClock(
    private val wallClock: () -> Long = System::currentTimeMillis,
    initialOffsetMillis: Long = 0L,
    initialLastEmittedMillis: Long = 0L,
) {
    private val offsetMillis = AtomicLong(initialOffsetMillis)
    private val lastEmittedMillis = AtomicLong(initialLastEmittedMillis)

    /** Met à jour le décalage avec le serveur (médiane calculée côté data). */
    fun updateOffset(newOffsetMillis: Long) {
        offsetMillis.set(newOffsetMillis)
    }

    /** Renvoie un horodatage en millisecondes, strictement croissant. */
    fun nowMillis(): Long {
        val corrected = wallClock() + offsetMillis.get()
        while (true) {
            val previous = lastEmittedMillis.get()
            val next = if (corrected > previous) corrected else previous + 1
            if (lastEmittedMillis.compareAndSet(previous, next)) return next
        }
    }

    /** Renvoie l'horodatage courant en [Instant]. */
    fun now(): Instant = Instant.ofEpochMilli(nowMillis())
}
