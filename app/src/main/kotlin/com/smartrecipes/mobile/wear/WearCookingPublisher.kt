package com.smartrecipes.mobile.wear

import android.content.Context
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.smartrecipes.mobile.cooking.CookingSession
import com.smartrecipes.mobile.cooking.CookingSessionManager
import com.smartrecipes.mobile.cooking.KitchenTimer
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearcooking.WearCookingCodec
import com.smartrecipes.shared.wearcooking.WearCookingCommand
import com.smartrecipes.shared.wearcooking.WearCookingPaths
import com.smartrecipes.shared.wearcooking.WearCookingState
import com.smartrecipes.shared.wearcooking.WearTimer
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Recette en cours → état affiché par la montre (fonction pure, testée). */
object WearCookingMapper {

    fun state(session: CookingSession?, recipe: Recipe?, timers: List<KitchenTimer>, now: Long): WearCookingState {
        val wearTimers = timers.map(::timer)
        if (session == null || recipe == null) {
            return if (wearTimers.isEmpty()) {
                WearCookingState.IDLE
            } else {
                WearCookingState(
                    active = true,
                    timers = wearTimers
                )
            }
        }
        val steps = recipe.steps.sortedBy { it.position }
        val step = steps.getOrNull(session.stepIndex)
        val text = step?.text.orEmpty()
        return WearCookingState(
            active = true,
            recipeId = session.recipeId,
            title = session.title,
            stepIndex = session.stepIndex,
            stepCount = steps.size,
            stepText = text,
            stepTimerSeconds = step?.let { it.timerSeconds ?: TimerDetector.detect(it.text) },
            stepIngredients = recipe.ingredients
                .filter { it.name.isNotBlank() && text.contains(it.name, ignoreCase = true) }
                .map {
                    IngredientText.line(
                        it,
                        recipeServings = recipe.servings,
                        requestedServings = session.servings
                    )
                },
            timers = wearTimers,
            publishedAt = now
        )
    }

    private fun timer(t: KitchenTimer) = WearTimer(
        id = t.id,
        label = t.label,
        stepIndex = t.stepIndex,
        totalSeconds = t.totalSeconds,
        endsAtMillis = t.endsAtMillis,
        pausedRemainingSeconds = t.pausedRemainingSeconds
    )
}

/**
 * Publie la cuisine en cours pour la montre (Data Layer, élément `/cooking/state`) : à chaque
 * changement d'étape ou de minuteur seulement (pas à chaque seconde, la montre décompte seule).
 * Sans montre, l'élément reste local au téléphone : coût négligeable.
 */
@Singleton
class WearCookingPublisher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val kitchen: CookingSessionManager,
    private val recipes: RecipeRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var last: WearCookingState? = null
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            kitchen.state
                .map { it.session to it.timers }
                .distinctUntilChanged()
                .flatMapLatest { (session, timers) ->
                    val id = session?.recipeId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    if (id == null) {
                        flowOf(WearCookingMapper.state(null, null, timers, System.currentTimeMillis()))
                    } else {
                        recipes.observeRecipe(
                            id
                        ).map { WearCookingMapper.state(session, it, timers, System.currentTimeMillis()) }
                    }
                }
                .collect(::publish)
        }
    }

    private suspend fun publish(state: WearCookingState) {
        if (state.sameAs(last)) return
        last = state
        try {
            val request = PutDataMapRequest.create(WearCookingPaths.STATE).apply {
                dataMap.putByteArray(WearCookingPaths.KEY_PAYLOAD, WearCookingCodec.encodeState(state))
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(request).await()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("wear_cooking_publish_failed type=${e::class.simpleName}")
        }
    }
}

/**
 * Commandes de la montre (`/cooking/command`) : étape précédente / suivante, minuteur de l'étape,
 * pause, +1 min, arrêt. Appliquées à la cuisine du téléphone, qui republie l'état.
 */
@AndroidEntryPoint
class CookingCommandListenerService : WearableListenerService() {

    @Inject lateinit var kitchen: CookingSessionManager

    @Inject lateinit var recipes: RecipeRepository

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path != WearCookingPaths.COMMAND) return
        val command = WearCookingCodec.decodeCommand(messageEvent.data) ?: run {
            AppLogger.warn("wear_msg_invalid")
            return
        }
        val session = kitchen.state.value.session
        when (command.action) {
            WearCookingCommand.Action.PREVIOUS -> session?.let { kitchen.goTo(it.stepIndex - 1) }
            WearCookingCommand.Action.NEXT -> session?.let { kitchen.goTo(it.stepIndex + 1) }
            WearCookingCommand.Action.START_TIMER -> session?.let(::startStepTimer)
            WearCookingCommand.Action.TOGGLE_TIMER -> command.timerId?.let(kitchen::toggleTimer)
            WearCookingCommand.Action.ADD_MINUTE -> command.timerId?.let(kitchen::addMinute)
            WearCookingCommand.Action.STOP_TIMER -> command.timerId?.let(kitchen::stopTimer)
        }
    }

    private fun startStepTimer(session: CookingSession) {
        val id = runCatching { UUID.fromString(session.recipeId) }.getOrNull() ?: return
        // onMessageReceived s'exécute hors du thread principal : lecture locale bornée.
        val recipe = runBlocking {
            withTimeoutOrNull(READ_TIMEOUT_MILLIS) { recipes.observeRecipe(id).first() }
        } ?: return
        val step = recipe.steps.sortedBy { it.position }.getOrNull(session.stepIndex) ?: return
        val seconds = step.timerSeconds ?: TimerDetector.detect(step.text) ?: return
        kitchen.startTimer(session.recipeId, session.title, session.stepIndex, seconds)
    }

    private companion object {
        const val READ_TIMEOUT_MILLIS = 3_000L
    }
}
