package com.smartrecipes.mobile.cooking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.kitchen.CookingSession
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath

/** Gestes de l'écran de cuisine. [onAsk] nul : assistant IA coupé dans les réglages. */
internal class CookingActions(
    val onMinimize: () -> Unit,
    val onStop: () -> Unit,
    val onDone: () -> Unit,
    val onGoTo: (Int) -> Unit,
    val onServings: (Int) -> Unit,
    val onHandsFree: () -> Unit,
    val onStartTimer: (step: Int, seconds: Int) -> Unit,
    val onToggleTimer: (String) -> Unit,
    val onAddMinute: (String) -> Unit,
    val onStopTimer: (String) -> Unit,
    val onAsk: (() -> Unit)?
)

/**
 * Mise en page de la recette en cours : en-tête mince, étape sur toute la place restante, puis les
 * gestes sous le pouce (ingrédients, question, étape suivante). [chat] : conversation affichée à la
 * place de l'étape. Sans accès aux données : dessinée telle quelle par CookingScreenshotTest.
 */
@Composable
internal fun CookingLayout(
    recipe: Recipe,
    session: CookingSession,
    state: KitchenState,
    pager: PagerState,
    handsFree: Boolean,
    hasConversation: Boolean,
    actions: CookingActions,
    chat: (@Composable (Modifier) -> Unit)? = null
) {
    var ingredientsOpen by rememberSaveable { mutableStateOf(false) }
    val page = pager.currentPage
    Surface(Modifier.fillMaxSize().testTag(CookingPanelTestTags.PANEL)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().displayCutoutPadding()) {
            val people = recipe.servings?.let { session.servings ?: it }
            // Écran bas (téléphone couché) : le nombre de personnes monte dans l'en-tête.
            val compact = LocalConfiguration.current.screenHeightDp < COMPACT_HEIGHT_DP
            CookingHeader(recipe.title, page, recipe.steps.size, handsFree, actions, people.takeIf { compact })
            if (chat == null) StepProgress(count = recipe.steps.size, current = page, onSelect = actions.onGoTo)
            if (handsFree) {
                Text(
                    stringResource(R.string.cooking_hands_free_on),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = ScreenPadding)
                )
            }
            OtherTimers(
                state = state,
                currentRecipeId = session.recipeId,
                currentStep = page,
                onSelect = actions.onGoTo,
                onToggle = actions.onToggleTimer
            )
            if (chat != null) {
                chat(Modifier.weight(1f).imePadding())
            } else {
                HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { index ->
                    StepPage(recipe, index, session.servings, state, actions)
                }
                CookingFooter(
                    recipe = recipe,
                    index = page,
                    people = people,
                    hasConversation = hasConversation,
                    onIngredients = { ingredientsOpen = true },
                    actions = actions
                )
            }
        }
    }
    if (ingredientsOpen) {
        CookingIngredientsSheet(
            recipe = recipe,
            servings = session.servings,
            onServings = actions.onServings,
            onDismiss = { ingredientsOpen = false }
        )
    }
}

@Composable
private fun CookingHeader(
    title: String,
    step: Int,
    count: Int,
    handsFree: Boolean,
    actions: CookingActions,
    people: Int?
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = actions.onMinimize) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.cooking_collapse))
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(com.smartrecipes.shared.R.string.kitchen_step_of, step + 1, count),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        people?.let { ServingsStepper(it, actions.onServings) }
        IconToggleButton(checked = handsFree, onCheckedChange = { actions.onHandsFree() }) {
            Icon(
                if (handsFree) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                contentDescription = stringResource(R.string.cooking_hands_free)
            )
        }
        TextButton(onClick = actions.onStop) { Text(stringResource(R.string.stop)) }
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

/**
 * Bas de l'écran : aperçu de l'étape suivante, liste complète des ingrédients et question à
 * l'assistant, puis les grands boutons d'étape (faciles à toucher avec les mains occupées).
 */
@Composable
private fun CookingFooter(
    recipe: Recipe,
    index: Int,
    people: Int?,
    hasConversation: Boolean,
    onIngredients: () -> Unit,
    actions: CookingActions
) {
    // Écran bas (téléphone couché) : tout sur une ligne, sans aperçu, la place reste à l'étape.
    val compact = LocalConfiguration.current.screenHeightDp < COMPACT_HEIGHT_DP
    val next = remember(recipe, index, people) {
        recipe.steps.getOrNull(index + 1)?.let { StepQuantities.text(recipe, it, people) }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = if (compact) 6.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (compact) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HelpButtons(hasConversation, onIngredients, actions.onAsk, Modifier.weight(1f))
                StepButtons(index, next == null, actions, 48.dp, Modifier.weight(1f))
            }
        } else {
            if (next != null || people != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        next?.let { stringResource(R.string.cooking_up_next, it) }.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    people?.let { ServingsStepper(it, actions.onServings) }
                }
            }
            HelpButtons(hasConversation, onIngredients, actions.onAsk, Modifier.fillMaxWidth())
            StepButtons(index, next == null, actions, 64.dp, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun HelpButtons(
    hasConversation: Boolean,
    onIngredients: () -> Unit,
    onAsk: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HelpButton(
            text = stringResource(R.string.detail_tab_ingredients),
            icon = Icons.Outlined.Checklist,
            onClick = onIngredients,
            modifier = Modifier.weight(1f).testTag(CookingPanelTestTags.INGREDIENTS)
        )
        if (onAsk != null) {
            HelpButton(
                text = stringResource(
                    if (hasConversation) R.string.cooking_resume_question else R.string.cooking_ask_question
                ),
                icon = Icons.Rounded.AutoAwesome,
                onClick = onAsk,
                modifier = Modifier.weight(1f).testTag(CookingAssistantTestTags.OPEN)
            )
        }
    }
}

@Composable
private fun HelpButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        contentPadding = PaddingValues(horizontal = 12.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Box(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StepButtons(
    index: Int,
    isLast: Boolean,
    actions: CookingActions,
    height: Dp,
    modifier: Modifier = Modifier
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = { actions.onGoTo(index - 1) },
            enabled = index > 0,
            modifier = Modifier.height(height),
            shape = RoundedCornerShape(20.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.cooking_previous_step)
            )
        }
        Button(
            onClick = { if (isLast) actions.onDone() else actions.onGoTo(index + 1) },
            modifier = Modifier.weight(1f).height(height).testTag(CookingPanelTestTags.NEXT),
            shape = RoundedCornerShape(20.dp)
        ) {
            Text(
                stringResource(if (isLast) R.string.cooking_finish_recipe else R.string.cooking_next_step),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!isLast) {
                Box(Modifier.width(8.dp))
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
