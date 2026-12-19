package com.smartrecipes.shared.kitchen

import kotlinx.serialization.Serializable

/**
 * Minuteur de cuisine (design §12.2) : un par étape, plusieurs en parallèle, indépendants de
 * l'étape affichée. Décompte en temps absolu ([endsAtMillis]) : exact même si l'application est
 * suspendue. En pause, seul [pausedRemainingSeconds] compte.
 */
@Serializable
data class KitchenTimer(
    val id: String,
    val recipeId: String,
    val recipeTitle: String,
    val stepIndex: Int,
    val totalSeconds: Int,
    val endsAtMillis: Long?,
    val pausedRemainingSeconds: Int?,
    /**
     * Libellé d'un minuteur libre (proposé par l'assistant : « Cuisson des pâtes », « Four 180 °C »),
     * affiché à la place de « Étape N ». Null : minuteur de l'étape (un seul par étape).
     */
    val label: String? = null
) {
    val running: Boolean get() = endsAtMillis != null

    /** Libellé court « Étape 3 » : ressource partagée `kitchen_step` (numéro = [stepIndex] + 1). */
    val stepNumber: Int get() = stepIndex + 1

    fun remainingSeconds(now: Long): Int = when {
        endsAtMillis != null -> ((endsAtMillis - now + MILLIS - 1) / MILLIS).toInt().coerceAtLeast(0)
        else -> pausedRemainingSeconds ?: totalSeconds
    }

    fun finished(now: Long): Boolean = running && remainingSeconds(now) == 0

    fun progress(now: Long): Float =
        if (totalSeconds <= 0) 1f else (1f - remainingSeconds(now).toFloat() / totalSeconds).coerceIn(0f, 1f)

    companion object {
        private const val MILLIS = 1_000L

        fun idFor(recipeId: String, stepIndex: Int) = "$recipeId:$stepIndex"

        fun start(recipeId: String, title: String, stepIndex: Int, seconds: Int, now: Long, label: String? = null) =
            KitchenTimer(
                // Un minuteur libre a son propre id : il s'ajoute à celui de l'étape sans le remplacer.
                id = if (label == null) idFor(recipeId, stepIndex) else "${idFor(recipeId, stepIndex)}:$now",
                recipeId = recipeId,
                recipeTitle = title,
                stepIndex = stepIndex,
                totalSeconds = seconds,
                endsAtMillis = now + seconds * MILLIS,
                pausedRemainingSeconds = null,
                label = label
            )
    }
}

/** Transitions pures d'un minuteur (testées sans horloge réelle). */
object TimerMath {
    private const val MILLIS = 1_000L
    const val MINUTE = 60

    /** Pause ↔ reprise ; un minuteur terminé ne repart pas (« +1 min » le relance). */
    fun toggle(timer: KitchenTimer, now: Long): KitchenTimer = when {
        timer.finished(now) -> timer
        timer.running -> timer.copy(endsAtMillis = null, pausedRemainingSeconds = timer.remainingSeconds(now))
        else -> timer.copy(endsAtMillis = now + timer.remainingSeconds(now) * MILLIS, pausedRemainingSeconds = null)
    }

    /**
     * Une minute de plus. En marche (y compris terminé, qui garde son heure de fin) : repart pour
     * le temps restant + 1 min ; en pause : reste en pause avec une minute de plus.
     */
    fun addMinute(timer: KitchenTimer, now: Long): KitchenTimer {
        val remaining = timer.remainingSeconds(now) + MINUTE
        return timer.copy(
            totalSeconds = timer.totalSeconds + MINUTE,
            endsAtMillis = if (timer.running) now + remaining * MILLIS else null,
            pausedRemainingSeconds = if (timer.running) null else remaining
        )
    }

    /** « 14:32 », ou « 1:05:00 » au-delà d'une heure. */
    fun formatClock(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val mm = m.toString().padStart(2, '0')
        val ss = s.toString().padStart(2, '0')
        return if (h > 0) "$h:$mm:$ss" else "$m:$ss".padStart(5, '0')
    }
}
