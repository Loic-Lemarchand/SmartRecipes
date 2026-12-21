package com.smartrecipes.shared.kitchen

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import com.smartrecipes.shared.logging.AppLogger
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
import kotlinx.serialization.Serializable

/** Recette en cours de cuisine et étape affichée. */
@Serializable
data class CookingSession(
    val recipeId: String,
    val title: String,
    val stepIndex: Int,
    val stepCount: Int,
    val servings: Int?
)

/**
 * État global de la cuisine : la recette en cours (une à la fois), les minuteurs (plusieurs, toutes
 * recettes), l'heure de référence pour l'affichage et l'ouverture du panneau (téléphone).
 * [revision] : instant (ms) du dernier changement de recette, d'étape ou de minuteur, sur cet
 * appareil ou reçu de l'autre ; sert à départager téléphone et montre (le plus récent gagne).
 */
data class KitchenState(
    val session: CookingSession? = null,
    val timers: List<KitchenTimer> = emptyList(),
    val now: Long = 0L,
    val panelOpen: Boolean = false,
    val revision: Long = 0L
) {
    fun timerFor(recipeId: String, stepIndex: Int): KitchenTimer? =
        timers.firstOrNull { it.id == KitchenTimer.idFor(recipeId, stepIndex) }

    /** Minuteur le plus urgent : terminé d'abord, puis celui qui finit le plus tôt. */
    val mostUrgent: KitchenTimer?
        get() = timers.minByOrNull { if (it.finished(now)) -1 else it.remainingSeconds(now) }

    /** Mini-barre : quelque chose cuit et le panneau est replié. */
    val showMiniBar: Boolean get() = !panelOpen && (session != null || timers.isNotEmpty())

    /** Ce qui est partagé entre le téléphone et la montre. */
    fun snapshot() = KitchenSnapshot(session, timers, revision)
}

/**
 * Cuisine partagée téléphone ↔ montre (Data Layer, `/kitchen/state`) : recette, étape et
 * minuteurs, horodatés par [revision]. Les minuteurs sont en temps absolu : chaque appareil
 * décompte seul.
 */
@Serializable
data class KitchenSnapshot(
    val session: CookingSession?,
    val timers: List<KitchenTimer>,
    val revision: Long
)

/** Effets propres à l'appareil : alarme de fin, service qui garde les minuteurs en vie. */
interface KitchenEffects {
    fun ring(timer: KitchenTimer)
    fun cancelAlarm(timerId: String)

    /** Appelé à chaque changement tant qu'il reste des minuteurs. */
    fun onTimersActive()
}

/**
 * Cuisine de l'application (design §12.1, §12.2), indépendante des écrans : changer d'étape, de
 * page ou replier le panneau n'arrête rien. Les minuteurs tournent en temps absolu ; l'alarme est
 * déléguée à [KitchenEffects]. L'étape est enregistrée (anti-rebond 2 s) dans `user_recipe_state`
 * pour être reprise plus tard, y compris sur un autre appareil. Le téléphone et la montre
 * s'échangent l'état complet en direct via [applyRemote] / [KitchenState.snapshot].
 *
 * [displayTicks] : vrai, [KitchenState.now] avance deux fois par seconde (écrans du téléphone) ; faux
 * (montre, 2026-12-21), le moteur dort jusqu'à la prochaine fin de minuteur et chaque décompte
 * affiché a sa propre horloge : ni écran entier redessiné, ni processeur réveillé pour rien.
 */
open class KitchenEngine(
    private val updateCookingProgress: UpdateCookingProgress,
    private val markCooked: MarkCooked,
    private val effects: KitchenEffects,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val displayTicks: Boolean = true
) {
    private val _state = MutableStateFlow(KitchenState(now = clock()))
    val state: StateFlow<KitchenState> = _state.asStateFlow()

    private var ticker: Job? = null
    private val alarmed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val progress = CookingProgressDebouncer(scope) { step -> persist(step) }

    // --- Session ---

    /** Commence (ou reprend) [recipe] à l'étape [stepIndex] et ouvre le panneau. */
    fun start(recipe: Recipe, stepIndex: Int = 0, servings: Int? = recipe.servings) {
        if (recipe.steps.isEmpty()) return
        val step = stepIndex.coerceIn(0, recipe.steps.lastIndex)
        changeLocally {
            it.copy(
                session = CookingSession(recipe.id.toString(), recipe.title, step, recipe.steps.size, servings),
                panelOpen = true
            )
        }
        progress.onStep(step)
    }

    fun goTo(stepIndex: Int) {
        val session = _state.value.session ?: return
        val step = stepIndex.coerceIn(0, session.stepCount - 1)
        if (step == session.stepIndex) return
        changeLocally { it.copy(session = session.copy(stepIndex = step)) }
        progress.onStep(step)
    }

    /** Cuisine pour [servings] personnes : quantités des étapes recalculées, gardé avec la progression. */
    fun setServings(servings: Int) {
        val session = _state.value.session ?: return
        if (servings <= 0 || servings == session.servings) return
        changeLocally { it.copy(session = session.copy(servings = servings)) }
        progress.onStep(session.stepIndex)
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
        val stopped = _state.value.timers.filter { it.recipeId == session.recipeId }
        changeLocally { state ->
            state.copy(
                session = null,
                panelOpen = false,
                timers = state.timers - stopped.toSet()
            )
        }
        stopped.forEach { alarmed.remove(it.id) }
        stopped.forEach { effects.cancelAlarm(it.id) }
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

    /**
     * Déconnexion ou changement de compte (2026-11-09) : plus de cuisine ni de minuteur, et cet état
     * vide est publié avec une nouvelle révision, même s'il n'y avait rien en cours. Sans lui, l'état
     * encore publié par l'autre appareil (cuisine d'hier) ranimait la cuisine à chaque ouverture.
     */
    fun clear() {
        finish(cooked = false)
        val stopped = _state.value.timers
        stopped.forEach {
            alarmed.remove(it.id)
            effects.cancelAlarm(it.id)
        }
        changeLocally { it.copy(session = null, timers = emptyList(), panelOpen = false) }
        onTimersChanged()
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

    /** Minuteur de l'étape, ou minuteur libre en plus de celui de l'étape si [label] est donné. */
    fun startTimer(recipeId: String, title: String, stepIndex: Int, seconds: Int, label: String? = null) {
        if (seconds <= 0) return
        val timer = KitchenTimer.start(recipeId, title, stepIndex, seconds, clock(), label?.takeIf { it.isNotBlank() })
        alarmed.remove(timer.id)
        changeLocally { state ->
            state.copy(timers = state.timers.filterNot { it.id == timer.id } + timer)
        }
        onTimersChanged()
    }

    fun toggleTimer(id: String) = updateTimer(id) { TimerMath.toggle(it, clock()) }

    fun addMinute(id: String) {
        // Alarme en cours : une minute de plus la fait taire, elle sonnera à la nouvelle échéance.
        if (alarmed.remove(id)) effects.cancelAlarm(id)
        updateTimer(id) { TimerMath.addMinute(it, clock()) }
    }

    fun stopTimer(id: String) {
        alarmed.remove(id)
        effects.cancelAlarm(id)
        changeLocally { state -> state.copy(timers = state.timers.filterNot { it.id == id }) }
        onTimersChanged()
    }

    private fun updateTimer(id: String, transform: (KitchenTimer) -> KitchenTimer) {
        changeLocally { state -> state.copy(timers = state.timers.map { if (it.id == id) transform(it) else it }) }
        onTimersChanged()
    }

    // --- Autre appareil ---

    /**
     * État reçu de l'autre appareil : adopté s'il est plus récent que le nôtre (le dernier geste
     * gagne, sur le téléphone comme sur la montre). Un état de plus de 12 h est ignoré (cuisine
     * abandonnée, design §12.3). Vrai si l'état a été adopté.
     */
    fun applyRemote(snapshot: KitchenSnapshot): Boolean {
        val now = clock()
        val current = _state.value
        if (snapshot.revision <= current.revision || now - snapshot.revision > STALE_AFTER_MILLIS) return false
        val incomingIds = snapshot.timers.map { it.id }.toSet()
        current.timers.filter { it.id !in incomingIds }.forEach {
            alarmed.remove(it.id)
            effects.cancelAlarm(it.id)
        }
        // Minuteur prolongé sur l'autre appareil : l'alarme se tait ici et resonnera à la nouvelle fin.
        snapshot.timers.filter { !it.finished(now) }.forEach { timer ->
            if (alarmed.remove(timer.id)) effects.cancelAlarm(timer.id)
        }
        // Fin déjà signalée ailleurs depuis plus d'une minute : pas de nouvelle alarme ici.
        snapshot.timers
            .filter { t -> t.endsAtMillis?.let { now - it > LATE_ALARM_MILLIS } == true }
            .forEach { alarmed += it.id }
        _state.update {
            it.copy(
                session = snapshot.session,
                timers = snapshot.timers,
                revision = snapshot.revision,
                panelOpen = it.panelOpen && snapshot.session != null,
                now = now
            )
        }
        onTimersChanged()
        return true
    }

    /** Changement fait sur cet appareil : nouvelle révision, toujours croissante. */
    private fun changeLocally(transform: (KitchenState) -> KitchenState) {
        _state.update { state ->
            val now = clock()
            transform(state).copy(now = now, revision = maxOf(now, state.revision + 1))
        }
    }

    /** Démarre ou arrête le décompte et le service selon qu'il reste des minuteurs. */
    private fun onTimersChanged() {
        val hasTimers = _state.value.timers.isNotEmpty()
        // Sans décompte affiché, l'attente vise la prochaine échéance : à recalculer.
        if (!displayTicks) ticker?.cancel()
        if (hasTimers && ticker?.isActive != true) ticker = scope.launch { tick() }
        if (hasTimers) {
            runCatching { effects.onTimersActive() }
                .onFailure { AppLogger.warn("timer_service_unavailable type=${it::class.simpleName}") }
        }
    }

    private suspend fun tick() {
        while (_state.value.timers.isNotEmpty()) {
            checkTimers()
            val wait = if (displayTicks) TICK_MILLIS else nextDeadlineMillis()?.let { it - clock() } ?: return
            delay(wait.coerceAtLeast(1))
        }
    }

    /** Fin du prochain minuteur qui n'a pas encore sonné ; null s'il n'y en a pas. */
    fun nextDeadlineMillis(): Long? {
        val now = clock()
        return _state.value.timers.filter { !it.finished(now) }.mapNotNull { it.endsAtMillis }.minOrNull()
    }

    /** Met l'heure à jour et fait sonner, une seule fois, chaque minuteur arrivé à sa fin. */
    fun checkTimers() {
        val now = clock()
        _state.update { it.copy(now = now) }
        _state.value.timers.filter { it.finished(now) && alarmed.add(it.id) }.forEach(effects::ring)
    }

    private companion object {
        const val TICK_MILLIS = 500L
        const val STALE_AFTER_MILLIS = 12 * 60 * 60 * 1000L
        const val LATE_ALARM_MILLIS = 60_000L
    }
}
