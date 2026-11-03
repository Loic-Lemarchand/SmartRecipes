package com.smartrecipes.mobile.cooking

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Anti-rebond de la progression en mode cuisine (design §12.1) : les changements d'étape rapides
 * (swipe) sont coalescés ; seule la dernière valeur est écrite après [debounceMillis] d'inactivité.
 * Pur et testable : le scope et le délai sont injectés.
 */
class CookingProgressDebouncer(
    private val scope: CoroutineScope,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MS,
    private val onFlush: suspend (step: Int) -> Unit,
) {
    private var pendingStep: Int? = null
    private var job: Job? = null

    /** Signale un changement d'étape ; déclenche l'écriture après le délai d'inactivité. */
    fun onStep(step: Int) {
        pendingStep = step
        job?.cancel()
        job = scope.launch {
            delay(debounceMillis)
            pendingStep?.let { onFlush(it) }
            pendingStep = null
        }
    }

    /** Force l'écriture immédiate (ex. sortie de l'écran). */
    suspend fun flushNow() {
        job?.cancel()
        pendingStep?.let { onFlush(it) }
        pendingStep = null
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 2_000L
    }
}
