package com.smartrecipes.mobile.cooking

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepIngredients
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath
import com.smartrecipes.shared.kitchen.VoiceCommand
import kotlinx.coroutines.launch

object CookingPanelTestTags {
    const val PANEL = "cooking_panel"
    const val NEXT = "cooking_next"
    const val START_TIMER = "cooking_start_timer"
}

/** Part de l'écran occupée par le panneau : la fiche reste visible au-dessus. */
private const val PANEL_HEIGHT = 0.68f

// Écran bas (téléphone couché, posé sur un support) : le panneau prend toute la hauteur, sinon
// l'étape et son minuteur n'avaient presque plus de place.
private const val COMPACT_HEIGHT_DP = 600

/**
 * Panneau de cuisine sur les deux tiers de l'écran (design §12.1) : une étape par page (glisser à
 * gauche/droite ou boutons), ingrédients de l'étape, minuteur de l'étape et pastilles des autres
 * minuteurs en cours. Le replier (glisser vers le bas) ne termine rien : la mini-barre prend le
 * relais. L'écran reste allumé tant que le panneau est ouvert.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookingPanel(recipe: Recipe, controls: KitchenControlsViewModel) {
    val state by controls.state.collectAsStateWithLifecycle()
    val session = state.session ?: return
    if (session.recipeId != recipe.id.toString() || !state.panelOpen || recipe.steps.isEmpty()) return

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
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

    ModalBottomSheet(
        onDismissRequest = controls::minimize,
        sheetState = sheetState,
        modifier = Modifier.testTag(CookingPanelTestTags.PANEL)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(if (LocalConfiguration.current.screenHeightDp < COMPACT_HEIGHT_DP) 1f else PANEL_HEIGHT)
                .navigationBarsPadding()
        ) {
            PanelHeader(
                title = recipe.title,
                step = pager.currentPage,
                count = recipe.steps.size,
                onMinimize = { scope.launch { sheetState.hide() }.invokeOnCompletion { controls.minimize() } },
                onFinish = { controls.finish(cooked = false) },
                handsFree = handsFree,
                onHandsFree = toggleHandsFree
            )
            if (handsFree) {
                Text(
                    stringResource(R.string.cooking_hands_free_on),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = ScreenPadding)
                )
            }
            if (!chatOpen) {
                StepProgress(count = recipe.steps.size, current = pager.currentPage, onSelect = controls::goTo)
            }
            OtherTimers(
                state = state,
                currentRecipeId = session.recipeId,
                currentStep = pager.currentPage,
                onSelect = controls::goTo,
                onToggle = controls::toggleTimer
            )
            // Mode IA avancée : la conversation avec l'assistant prend la place de l'étape.
            if (chatOpen) {
                AssistantChat(
                    recipe = recipe,
                    stepIndex = pager.currentPage,
                    viewModel = assistant,
                    state = assistantState,
                    gestures = KitchenGestures(
                        startTimer = { step, seconds, label ->
                            withNotifications { controls.startTimer(recipe, step, seconds, label) }
                        },
                        goToStep = { step ->
                            assistant.close()
                            controls.goTo(step)
                        },
                        setServings = controls::setServings
                    ),
                    modifier = Modifier.weight(1f).imePadding()
                )
            } else {
                HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                    StepPage(
                        recipe = recipe,
                        index = page,
                        state = state,
                        onStartTimer = { seconds -> requestTimer(page, seconds) },
                        controls = controls
                    )
                }
                if (heavyAi) {
                    AssistantEntry(
                        hasConversation = assistantState.recipeId == session.recipeId &&
                            assistantState.messages.isNotEmpty(),
                        onOpen = { assistant.open(session.recipeId) }
                    )
                }
            }
            if (!chatOpen) {
                PanelFooter(
                    index = pager.currentPage,
                    count = recipe.steps.size,
                    onPrevious = { controls.goTo(pager.currentPage - 1) },
                    onNext = { controls.goTo(pager.currentPage + 1) },
                    onDone = { controls.finish(cooked = true) }
                )
            }
        }
    }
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

@Composable
private fun PanelHeader(
    title: String,
    step: Int,
    count: Int,
    onMinimize: () -> Unit,
    onFinish: () -> Unit,
    handsFree: Boolean,
    onHandsFree: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMinimize) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.cooking_collapse))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(com.smartrecipes.shared.R.string.kitchen_step_of, step + 1, count),
                style = MaterialTheme.typography.titleMedium
            )
        }
        IconToggleButton(checked = handsFree, onCheckedChange = { onHandsFree() }) {
            Icon(
                if (handsFree) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                contentDescription = stringResource(R.string.cooking_hands_free)
            )
        }
        TextButton(onClick = onFinish) { Text(stringResource(R.string.stop)) }
    }
}

/** Segments cliquables : aller directement à une étape. */
@Composable
private fun StepProgress(count: Int, current: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(18.dp)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (i <= current) colors.primary else colors.outlineVariant)
                )
            }
        }
    }
}

/** Minuteurs des autres étapes (ou recettes) : pastilles ; toucher = aller à l'étape. */
@Composable
private fun OtherTimers(
    state: KitchenState,
    currentRecipeId: String,
    currentStep: Int,
    onSelect: (Int) -> Unit,
    onToggle: (String) -> Unit
) {
    // Le minuteur de l'étape affichée a sa grande carte ; les minuteurs libres restent en pastille.
    val others = state.timers.filterNot { it.id == KitchenTimer.idFor(currentRecipeId, currentStep) }
    if (others.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        others.forEach { timer ->
            TimerPill(
                timer = timer,
                now = state.now,
                onClick = { if (timer.recipeId == currentRecipeId) onSelect(timer.stepIndex) },
                onToggle = { onToggle(timer.id) }
            )
        }
    }
}

/** Pastille de minuteur : étape, temps restant, pause/reprise. Terminé : couleur d'alerte. */
@Composable
fun TimerPill(
    timer: KitchenTimer,
    now: Long,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val finished = timer.finished(now)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (finished) colors.errorContainer else colors.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val content = if (finished) colors.onErrorContainer else colors.onSecondaryContainer
        Text(
            timer.label ?: stringResource(com.smartrecipes.shared.R.string.kitchen_step, timer.stepNumber),
            style = MaterialTheme.typography.labelMedium,
            color = content
        )
        Text(
            if (finished) stringResource(R.string.timer_done) else TimerMath.formatClock(timer.remainingSeconds(now)),
            style = MaterialTheme.typography.labelLarge,
            color = content
        )
        if (!finished) {
            IconButton(onClick = onToggle, modifier = Modifier.size(32.dp)) {
                Icon(
                    if (timer.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (timer.running) R.string.timer_pause else R.string.timer_resume
                    ),
                    tint = content,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Box(Modifier.width(8.dp))
        }
    }
}

@Composable
private fun StepPage(
    recipe: Recipe,
    index: Int,
    state: KitchenState,
    onStartTimer: (Int) -> Unit,
    controls: KitchenControlsViewModel
) {
    val step = recipe.steps[index]
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        val servings = state.session?.takeIf { it.recipeId == recipe.id.toString() }?.servings
        val text = remember(recipe, index, servings) { StepQuantities.text(recipe, step, servings) }
        Text(text, style = MaterialTheme.typography.headlineSmall)
        // Durée enregistrée, sinon lue dans le texte (« cuire 20 min ») : vaut aussi pour les anciennes recettes.
        val seconds = step.timerSeconds ?: TimerDetector.detect(step.text)
        val timer = state.timerFor(recipe.id.toString(), index)
        when {
            timer != null -> TimerCard(
                timer = timer,
                now = state.now,
                onToggle = { controls.toggleTimer(timer.id) },
                onAddMinute = { controls.addMinute(timer.id) },
                onStop = { controls.stopTimer(timer.id) }
            )
            seconds != null && seconds > 0 -> Button(
                onClick = { onStartTimer(seconds) },
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag(CookingPanelTestTags.START_TIMER),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SmartRecipesTheme.brand.accent,
                    contentColor = SmartRecipesTheme.brand.onAccent
                )
            ) {
                Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(20.dp))
                Box(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.timer_start_with, TimerMath.formatClock(seconds)),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        // Corrigé le 2026-11-08 : ingrédients trouvés malgré pluriels, accents, « l'ail », « la crème »
        // (StepIngredients), et toujours avec leur quantité, ajustée aux portions choisies : le texte
        // d'origine d'un import IA ne contient souvent que le nom.
        val found = remember(recipe, index) { StepIngredients.inStep(step.text, recipe.ingredients) }
        // Revue utilisateur 2026-12-14 : à la première étape, si aucun nom n'est cité (« Couper la viande »
        // pour « veau (épaule) »), toute la liste en « Mise en place » plutôt que rien.
        val miseEnPlace = index == 0 && found.isEmpty()
        val stepIngredients = if (miseEnPlace) recipe.ingredients else found
        if (stepIngredients.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(
                    stringResource(if (miseEnPlace) R.string.cooking_mise_en_place else R.string.cooking_for_this_step)
                )
                stepIngredients.forEach { ingredient ->
                    Text(
                        IngredientText.line(ingredient, recipeServings = recipe.servings, requestedServings = servings),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TimerCard(
    timer: KitchenTimer,
    now: Long,
    onToggle: () -> Unit,
    onAddMinute: () -> Unit,
    onStop: () -> Unit
) {
    val brand = SmartRecipesTheme.brand
    val colors = MaterialTheme.colorScheme
    val finished = timer.finished(now)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (finished) colors.errorContainer else colors.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        finished -> stringResource(R.string.timer_finished)
                        timer.running -> stringResource(R.string.timer)
                        else -> stringResource(R.string.timer_paused)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant
                )
                Text(
                    TimerMath.formatClock(timer.remainingSeconds(now)),
                    style = MaterialTheme.typography.displaySmall
                )
            }
            if (!finished) {
                FilledTonalIconButton(onClick = onToggle, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (timer.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (timer.running) R.string.timer_pause else R.string.timer_resume
                        ),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
        LinearProgressIndicator(
            progress = { timer.progress(now) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = brand.accent,
            trackColor = colors.outlineVariant,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onAddMinute, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Text("+1 min")
            }
            OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Box(Modifier.width(6.dp))
                Text(stringResource(if (finished) R.string.timer_stop_alarm else R.string.stop))
            }
        }
    }
}

@Composable
private fun PanelFooter(index: Int, count: Int, onPrevious: () -> Unit, onNext: () -> Unit, onDone: () -> Unit) {
    val isLast = index == count - 1
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = index > 0,
            modifier = Modifier.height(56.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.cooking_previous_step)
            )
        }
        Button(
            onClick = { if (isLast) onDone() else onNext() },
            modifier = Modifier.weight(1f).height(56.dp).testTag(CookingPanelTestTags.NEXT),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(
                stringResource(if (isLast) R.string.cooking_finish_recipe else R.string.cooking_next_step),
                style = MaterialTheme.typography.labelLarge
            )
            if (!isLast) {
                Box(Modifier.width(8.dp))
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
