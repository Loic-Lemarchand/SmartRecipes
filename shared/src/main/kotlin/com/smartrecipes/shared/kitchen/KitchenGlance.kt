package com.smartrecipes.shared.kitchen

/**
 * Résumé de la cuisine en cours pour un coup d'œil (tuile et complication de la montre,
 * 2026-12-07) : recette, étape, et le minuteur le plus urgent (fin prévue, ou temps restant s'il
 * est en pause). Null : rien ne cuit.
 */
data class KitchenGlance(
    val title: String,
    /** Étape affichée, comptée à partir de 1, et nombre d'étapes (0 : pas de recette, minuteur seul). */
    val step: Int,
    val stepCount: Int,
    /** Fin du minuteur le plus urgent s'il tourne (millisecondes). */
    val timerEndsAtMillis: Long?,
    /** Temps restant d'un minuteur en pause, ou 0 s'il a sonné. */
    val timerRemainingSeconds: Int?,
    val timerFinished: Boolean
) {
    companion object {
        fun of(state: KitchenState, now: Long): KitchenGlance? {
            val session = state.session
            val timer = state.copy(now = now).mostUrgent
            if (session == null && timer == null) return null
            val finished = timer?.finished(now) == true
            return KitchenGlance(
                title = session?.title ?: timer?.recipeTitle.orEmpty(),
                step = (session?.stepIndex ?: timer?.stepIndex ?: 0) + 1,
                stepCount = session?.stepCount ?: 0,
                timerEndsAtMillis = timer?.takeIf { it.running && !finished }?.endsAtMillis,
                timerRemainingSeconds = timer?.takeIf { !it.running || finished }?.let {
                    if (finished) 0 else it.remainingSeconds(now)
                },
                timerFinished = finished
            )
        }
    }
}
