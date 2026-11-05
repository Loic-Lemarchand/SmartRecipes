package com.smartrecipes.mobile.cooking

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Recette en cours de cuisine et étape affichée. */
data class CookingSession(
    val recipeId: String,
    val title: String,
    val stepIndex: Int,
    val stepCount: Int,
    val servings: Int?
)

/**
 * État global de la cuisine : la recette en cours (une à la fois), les minuteurs (plusieurs, toutes
 * recettes), l'heure de référence pour l'affichage et l'ouverture du panneau.
 */
data class KitchenState(
    val session: CookingSession? = null,
    val timers: List<KitchenTimer> = emptyList(),
    val now: Long = 0L,
    val panelOpen: Boolean = false
) {
    fun timerFor(recipeId: String, stepIndex: Int): KitchenTimer? =
        timers.firstOrNull { it.id == KitchenTimer.idFor(recipeId, stepIndex) }

    /** Minuteur le plus urgent : terminé d'abord, puis celui qui finit le plus tôt. */
    val mostUrgent: KitchenTimer?
        get() = timers.minByOrNull { if (it.finished(now)) -1 else it.remainingSeconds(now) }

    /** Mini-barre : quelque chose cuit et le panneau est replié. */
    val showMiniBar: Boolean get() = !panelOpen && (session != null || timers.isNotEmpty())
}

/**
 * Cuisine de l'application (design §12.1, §12.2), indépendante des écrans : changer d'étape, de
 * page ou replier le panneau n'arrête rien. Les minuteurs tournent en temps absolu ; un service
 * de premier plan ([KitchenTimerService]) garde l'application en vie et affiche le décompte, une
 * alarme sonne à la fin. L'étape est enregistrée (anti-rebond 2 s) pour être reprise plus tard,
 * y compris sur un autre appareil.
 */
@Singleton
class CookingSessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val updateCookingProgress: UpdateCookingProgress,
    private val markCooked: MarkCooked,
    private val alarms: KitchenAlarms
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(KitchenState(now = clock()))
    val state: StateFlow<KitchenState> = _state.asStateFlow()

    private var ticker: Job? = null
    private val alarmed = mutableSetOf<String>()
    private val progress = CookingProgressDebouncer(scope) { step -> persist(step) }

    // --- Session ---

    /** Commence (ou reprend) [recipe] à l'étape [stepIndex] et ouvre le panneau. */
    fun start(recipe: Recipe, stepIndex: Int = 0) {
        if (recipe.steps.isEmpty()) return
        val step = stepIndex.coerceIn(0, recipe.steps.lastIndex)
        _state.update {
            it.copy(
                session = CookingSession(recipe.id.toString(), recipe.title, step, recipe.steps.size, recipe.servings),
                panelOpen = true
            )
        }
        progress.onStep(step)
    }

    fun goTo(stepIndex: Int) {
        val session = _state.value.session ?: return
        val step = stepIndex.coerceIn(0, session.stepCount - 1)
        if (step == session.stepIndex) return
        _state.update { it.copy(session = session.copy(stepIndex = step)) }
        progress.onStep(step)
    }

    fun openPanel() = _state.update { it.copy(panelOpen = it.session != null) }

    /** Replie le panneau : la cuisine et les minuteurs continuent (mini-barre). */
    fun minimize() = _state.update { it.copy(panelOpen = false) }

    /**
     * Termine la cuisine. [cooked] : recette menée à son terme (historique « réalisée le… »).
     * Les minuteurs de la recette sont arrêtés.
     */
    fun finish(cooked: Boolean) {
        val session = _state.value.session ?: return
        _state.update { state ->
            state.copy(
                session = null,
                panelOpen = false,
                timers = state.timers.filterNot { it.recipeId == session.recipeId }
            )
        }
        alarmed.removeAll { it.startsWith(session.recipeId) }
        onTimersChanged()
        scope.launch {
            progress.flushNow()
            runCatching {
                val id = UUID.fromString(session.recipeId)
                updateCookingProgress(id, active = false, step = null, servings = null)
                if (cooked) markCooked(id)
            }.onFailure { AppLogger.warn("cooking_finish_failed type=${it::class.simpleName}") }
        }
    }

    private suspend fun persist(step: Int) {
        val session = _state.value.session ?: return
        runCatching {
            updateCookingProgress(
                UUID.fromString(session.recipeId),
                active = true,
                step = step,
                servings = session.servings
            )
        }.onFailure { AppLogger.warn("cooking_progress_failed type=${it::class.simpleName}") }
    }

    // --- Minuteurs ---

    fun startTimer(recipeId: String, title: String, stepIndex: Int, seconds: Int) {
        if (seconds <= 0) return
        val timer = KitchenTimer.start(recipeId, title, stepIndex, seconds, clock())
        alarmed.remove(timer.id)
        _state.update { state ->
            state.copy(
                timers = state.timers.filterNot { it.id == timer.id } + timer,
                now = clock()
            )
        }
        onTimersChanged()
    }

    fun toggleTimer(id: String) = updateTimer(id) { TimerMath.toggle(it, clock()) }

    fun addMinute(id: String) {
        alarmed.remove(id)
        updateTimer(id) { TimerMath.addMinute(it, clock()) }
    }

    fun stopTimer(id: String) {
        alarmed.remove(id)
        alarms.cancelAlarm(id)
        _state.update { state -> state.copy(timers = state.timers.filterNot { it.id == id }) }
        onTimersChanged()
    }

    private fun updateTimer(id: String, transform: (KitchenTimer) -> KitchenTimer) {
        _state.update { state ->
            state.copy(timers = state.timers.map { if (it.id == id) transform(it) else it }, now = clock())
        }
        onTimersChanged()
    }

    /** Démarre ou arrête le décompte et le service selon qu'il reste des minuteurs. */
    private fun onTimersChanged() {
        val hasTimers = _state.value.timers.isNotEmpty()
        if (hasTimers && ticker?.isActive != true) ticker = scope.launch { tick() }
        if (hasTimers) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, KitchenTimerService::class.java)
                )
            }
                .onFailure { AppLogger.warn("timer_service_unavailable type=${it::class.simpleName}") }
        }
    }

    private suspend fun tick() {
        while (_state.value.timers.isNotEmpty()) {
            val now = clock()
            _state.update { it.copy(now = now) }
            _state.value.timers.filter { it.finished(now) && it.id !in alarmed }.forEach { timer ->
                alarmed += timer.id
                alarms.ring(timer)
            }
            delay(TICK_MILLIS)
        }
    }

    private fun clock(): Long = System.currentTimeMillis()

    private companion object {
        const val TICK_MILLIS = 500L
    }
}
