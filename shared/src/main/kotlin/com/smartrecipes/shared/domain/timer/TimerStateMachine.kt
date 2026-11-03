package com.smartrecipes.shared.domain.timer

/** État d'un minuteur (design §12.2). */
enum class TimerState { RUNNING, PAUSED, FINISHED }

/**
 * Instantané pur d'un minuteur (design §12.2). `endsAt` : échéance absolue en ms (si RUNNING) ;
 * `remainingMillis` : temps restant mémorisé (si PAUSED/FINISHED).
 */
data class TimerSnapshot(
    val durationMillis: Long,
    val state: TimerState,
    val endsAtMillis: Long?,
    val remainingMillis: Long,
)

/**
 * Transitions pures d'un minuteur (design §12.2). Chaque transition prend l'instant courant
 * (`nowMillis`) et renvoie un nouvel instantané, sans effet de bord.
 */
object TimerStateMachine {

    /** Crée un minuteur en marche à partir d'une durée. */
    fun start(durationMillis: Long, nowMillis: Long): TimerSnapshot = TimerSnapshot(
        durationMillis = durationMillis,
        state = TimerState.RUNNING,
        endsAtMillis = nowMillis + durationMillis,
        remainingMillis = durationMillis,
    )

    /** Met en pause : fige le temps restant. */
    fun pause(snapshot: TimerSnapshot, nowMillis: Long): TimerSnapshot {
        if (snapshot.state != TimerState.RUNNING) return snapshot
        val remaining = remaining(snapshot, nowMillis)
        return snapshot.copy(
            state = if (remaining <= 0L) TimerState.FINISHED else TimerState.PAUSED,
            endsAtMillis = null,
            remainingMillis = remaining,
        )
    }

    /** Reprend un minuteur en pause : recalcule l'échéance. */
    fun resume(snapshot: TimerSnapshot, nowMillis: Long): TimerSnapshot {
        if (snapshot.state != TimerState.PAUSED) return snapshot
        return snapshot.copy(
            state = TimerState.RUNNING,
            endsAtMillis = nowMillis + snapshot.remainingMillis,
        )
    }

    /** Marque le minuteur terminé. */
    fun finish(snapshot: TimerSnapshot): TimerSnapshot = snapshot.copy(
        state = TimerState.FINISHED,
        endsAtMillis = null,
        remainingMillis = 0L,
    )

    /**
     * Reprend un minuteur après redémarrage de l'appareil (design §12.2) : si l'échéance est
     * passée, il devient FINISHED ; sinon il reste RUNNING.
     */
    fun recover(snapshot: TimerSnapshot, nowMillis: Long): TimerSnapshot {
        if (snapshot.state != TimerState.RUNNING) return snapshot
        val remaining = remaining(snapshot, nowMillis)
        return if (remaining <= 0L) finish(snapshot) else snapshot.copy(remainingMillis = remaining)
    }

    /** Temps restant en ms (0 si échu), selon l'état. */
    fun remaining(snapshot: TimerSnapshot, nowMillis: Long): Long = when (snapshot.state) {
        TimerState.RUNNING -> (snapshot.endsAtMillis ?: nowMillis).minus(nowMillis).coerceAtLeast(0L)
        TimerState.PAUSED -> snapshot.remainingMillis.coerceAtLeast(0L)
        TimerState.FINISHED -> 0L
    }
}
