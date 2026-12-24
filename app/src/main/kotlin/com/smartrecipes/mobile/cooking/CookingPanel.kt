package com.smartrecipes.mobile.cooking

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.kitchen.CookingSession
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.VoiceCommand

object CookingPanelTestTags {
    const val PANEL = "cooking_panel"
    const val NEXT = "cooking_next"
    const val START_TIMER = "cooking_start_timer"
    const val INGREDIENTS = "cooking_ingredients"
}

/**
 * Recette en cours, en plein écran (design §12.1 ; agrandie le 2026-12-24 à la demande du
 * propriétaire, elle n'occupait que les deux tiers) : une étape par page. La replier (flèche ou
 * retour du téléphone) ne termine rien : la mini-barre prend le relais. L'écran reste allumé tant
 * qu'elle est ouverte. Posée par-dessus la fiche, qui la contient.
 */
@Composable
fun CookingPanel(recipe: Recipe, controls: KitchenControlsViewModel) {
    val state by controls.state.collectAsStateWithLifecycle()
    val current = state.session?.takeIf { it.recipeId == recipe.id.toString() }
    val shown = current != null && state.panelOpen && recipe.steps.isNotEmpty()
    // Gardée pendant la fermeture : l'écran glisse vers le bas avec son contenu.
    var last by remember { mutableStateOf(current) }
    if (current != null && current != last) last = current
    AnimatedVisibility(
        visible = shown,
        enter = slideInVertically { it / 3 } + fadeIn(),
        exit = slideOutVertically { it / 3 } + fadeOut()
    ) {
        last?.let { CookingScreen(recipe, it, state, controls) }
    }
}

/** Comportement de l'écran : étape affichée, mains libres, assistant, minuteurs. */
@Composable
private fun CookingScreen(
    recipe: Recipe,
    session: CookingSession,
    state: KitchenState,
    controls: KitchenControlsViewModel
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val pager = rememberPagerState(initialPage = session.stepIndex) { recipe.steps.size }

    // Page ↔ étape de la session (boutons, pastilles, glissement).
    LaunchedEffect(session.stepIndex) {
        if (pager.currentPage != session.stepIndex) pager.animateScrollToPage(session.stepIndex)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { controls.goTo(it) }
    }

    val assistant: CookingAssistantViewModel = hiltViewModel()
    val heavyAi by assistant.heavyAi.collectAsStateWithLifecycle()
    val assistantState by assistant.state.collectAsStateWithLifecycle()
    val chatOpen = heavyAi && assistantState.open && assistantState.recipeId == session.recipeId

    val withNotifications = rememberNotificationGate()
    val requestTimer: (Int, Int) -> Unit = { step, seconds ->
        withNotifications { controls.startTimer(recipe, step, seconds) }
    }

    // Mains libres : commandes à la voix, étapes lues à voix haute (micro demandé au premier usage).
    val context = LocalContext.current
    var handsFree by rememberSaveable { mutableStateOf(false) }
    val noTimer = stringResource(R.string.cooking_no_timer)
    val spoken: (Int) -> String = { StepQuantities.text(recipe, recipe.steps[it], session.servings) }
    val voice = rememberHandsFree(handsFree) { speaker, command ->
        val page = pager.currentPage
        when (command) {
            VoiceCommand.NEXT -> controls.goTo((page + 1).coerceAtMost(recipe.steps.lastIndex))
            VoiceCommand.PREVIOUS -> controls.goTo((page - 1).coerceAtLeast(0))
            VoiceCommand.REPEAT -> speaker.speak(spoken(page))
            VoiceCommand.TIMER -> {
                val step = recipe.steps[page]
                val seconds = step.timerSeconds ?: TimerDetector.detect(step.text)
                if (seconds != null && seconds > 0) requestTimer(page, seconds) else speaker.speak(noTimer)
            }
        }
    }
    LaunchedEffect(handsFree, pager.settledPage) {
        if (handsFree) voice.speak(spoken(pager.settledPage))
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            handsFree = true
        } else {
            Toast.makeText(context, R.string.cooking_hands_free_denied, Toast.LENGTH_LONG).show()
        }
    }
    val toggleHandsFree: () -> Unit = {
        when {
            handsFree -> handsFree = false
            !voice.available ->
                Toast.makeText(context, R.string.cooking_hands_free_unavailable, Toast.LENGTH_LONG).show()
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> handsFree = true
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BackHandler { if (chatOpen) assistant.close() else controls.minimize() }

    val actions = CookingActions(
        onMinimize = controls::minimize,
        onStop = { controls.finish(cooked = false) },
        onDone = { controls.finish(cooked = true) },
        onGoTo = controls::goTo,
        onServings = controls::setServings,
        onHandsFree = toggleHandsFree,
        onStartTimer = requestTimer,
        onToggleTimer = controls::toggleTimer,
        onAddMinute = controls::addMinute,
        onStopTimer = controls::stopTimer,
        onAsk = if (heavyAi) ({ assistant.open(session.recipeId) }) else null
    )
    CookingLayout(
        recipe = recipe,
        session = session,
        state = state,
        pager = pager,
        handsFree = handsFree,
        hasConversation = assistantState.recipeId == session.recipeId && assistantState.messages.isNotEmpty(),
        actions = actions,
        // Mode IA avancée : la conversation avec l'assistant prend la place de l'étape.
        chat = if (chatOpen) {
            { chatModifier ->
                AssistantChat(
                    recipe = recipe,
                    stepIndex = pager.currentPage,
                    viewModel = assistant,
                    state = assistantState,
                    gestures = KitchenGestures(
                        // Question posée depuis la fiche (sans étape) : minuteur de l'étape affichée.
                        startTimer = { step, seconds, label ->
                            val at = step ?: pager.currentPage
                            withNotifications { controls.startTimer(recipe, at, seconds, label) }
                        },
                        goToStep = { step ->
                            assistant.close()
                            controls.goTo(step)
                        },
                        setServings = controls::setServings
                    ),
                    modifier = chatModifier
                )
            }
        } else {
            null
        }
    )
}

/** Démarre un minuteur, après avoir demandé une fois la permission des notifications (alarme). */
@Composable
internal fun rememberTimerStarter(start: (step: Int, seconds: Int) -> Unit): (Int, Int) -> Unit {
    val gate = rememberNotificationGate()
    return { step, seconds -> gate { start(step, seconds) } }
}

/**
 * Lance une action qui sonne (minuteur), après avoir demandé une fois la permission des
 * notifications ; l'action part aussi si la permission est refusée (alarme dans l'appli seulement).
 */
@Composable
internal fun rememberNotificationGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.invoke()
        pending = null
    }
    return { action ->
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pending = action
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }
}
