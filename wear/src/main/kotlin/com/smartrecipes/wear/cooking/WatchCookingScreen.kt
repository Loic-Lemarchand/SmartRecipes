package com.smartrecipes.wear.cooking

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepIngredients
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.kitchen.KitchenEngine
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath
import com.smartrecipes.wear.R
import com.smartrecipes.wear.ui.WatchList
import com.smartrecipes.wear.ui.entry
import com.smartrecipes.wear.ui.header
import com.smartrecipes.wear.ui.note

/**
 * Mode cuisine de la montre (EX-74) : étape en cours, ingrédients cités, minuteurs, étape
 * précédente / suivante. La montre cuisine seule ; le téléphone, s'il est là, suit en direct (et
 * inversement). [recipe] peut manquer un instant si le téléphone vient de lancer une recette que
 * la montre n'a pas encore synchronisée.
 */
@Composable
fun WatchCookingScreen(state: KitchenState, recipe: Recipe?, kitchen: KitchenEngine, onFinished: () -> Unit) {
    KeepScreenOn()
    val session = state.session
    val steps = recipe?.steps?.sortedBy { it.position }.orEmpty()
    val step = session?.let { steps.getOrNull(it.stepIndex) }
    WatchList(resetKey = session?.stepIndex) {
        if (session != null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        session.title,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        stringResource(
                            com.smartrecipes.shared.R.string.kitchen_step_of,
                            session.stepIndex + 1,
                            session.stepCount
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().semantics { heading() }
                    )
                }
            }
            if (step == null) {
                note(UiText.of(R.string.watch_syncing_recipe))
            } else {
                item {
                    Text(step.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
                }
                // Même recherche que le téléphone (pluriels, accents, « l'ail », « la crème »).
                recipe?.ingredients
                    ?.let { StepIngredients.inStep(step.text, it) }
                    ?.forEach { ingredient ->
                        item {
                            Text(
                                "• " + IngredientText.line(
                                    ingredient,
                                    recipeServings = recipe.servings,
                                    requestedServings = session.servings
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                val seconds = step.timerSeconds ?: TimerDetector.detect(step.text)
                if (seconds != null && state.timerFor(session.recipeId, session.stepIndex) == null) {
                    item {
                        FilledTonalButton(
                            onClick = {
                                kitchen.startTimer(session.recipeId, session.title, session.stepIndex, seconds)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            icon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                            label = { Text(stringResource(R.string.watch_timer)) },
                            secondaryLabel = { Text(TimerMath.formatClock(seconds)) }
                        )
                    }
                }
            }
        } else {
            header(UiText.of(R.string.watch_timers_running))
        }
        state.timers.forEach { timer -> item { TimerCard(timer, state.now, kitchen) } }
        if (session != null) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = { kitchen.goTo(session.stepIndex - 1) },
                        enabled = session.stepIndex > 0,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.watch_previous)) }
                    Button(
                        onClick = { kitchen.goTo(session.stepIndex + 1) },
                        enabled = session.stepIndex < session.stepCount - 1,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.watch_next)) }
                }
            }
            val last = session.stepIndex == session.stepCount - 1
            entry(UiText.of(if (last) R.string.watch_finish else R.string.watch_stop_cooking), tonal = !last) {
                kitchen.finish(cooked = last)
                onFinished()
            }
        } else if (state.timers.isEmpty()) {
            note(UiText.of(R.string.watch_nothing_cooking))
        }
    }
}

/**
 * Minuteur : anneau de progression et grand décompte, puis trois boutons icônes (pause / reprise,
 * +1 min, arrêt). Terminé : carte rouge « Terminé ! » (l'alarme vibre jusqu'à l'arrêt ou +1 min).
 */
@Composable
private fun TimerCard(timer: KitchenTimer, now: Long, kitchen: KitchenEngine) {
    val colors = MaterialTheme.colorScheme
    val finished = timer.finished(now)
    val paused = !timer.running
    val accent = when {
        finished -> colors.error
        paused -> colors.onSurfaceVariant
        else -> colors.primary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(if (finished) colors.errorContainer else colors.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            (timer.label ?: stringResource(com.smartrecipes.shared.R.string.kitchen_step, timer.stepNumber)) +
                if (paused && !finished) stringResource(R.string.watch_paused_suffix) else "",
            style = MaterialTheme.typography.labelSmall,
            color = if (finished) colors.onErrorContainer else colors.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(
                progress = { if (finished) 1f else 1f - timer.progress(now) },
                modifier = Modifier.size(34.dp),
                strokeWidth = 4.dp,
                colors = ProgressIndicatorDefaults.colors(indicatorColor = accent)
            )
            Text(
                if (finished) {
                    stringResource(
                        R.string.watch_timer_done
                    )
                } else {
                    TimerMath.formatClock(timer.remainingSeconds(now))
                },
                style = MaterialTheme.typography.numeralSmall.copy(fontFeatureSettings = "tnum"),
                color = if (finished) colors.onErrorContainer else colors.onSurface,
                maxLines = 1
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!finished) {
                TimerButton(
                    icon = if (timer.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    description = stringResource(
                        if (timer.running) R.string.watch_pause else R.string.watch_resume_timer
                    )
                ) { kitchen.toggleTimer(timer.id) }
            }
            TimerButton(Icons.Rounded.Add, stringResource(R.string.watch_add_minute)) { kitchen.addMinute(timer.id) }
            TimerButton(Icons.Rounded.Close, stringResource(R.string.watch_stop_timer), danger = finished) {
                kitchen.stopTimer(timer.id)
            }
        }
    }
}

@Composable
private fun TimerButton(icon: ImageVector, description: String, danger: Boolean = false, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp),
        colors = if (danger) {
            IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        }
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp))
    }
}

/** Écran allumé pendant la cuisine (Ex. 35.6). */
@Composable
private fun KeepScreenOn() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
