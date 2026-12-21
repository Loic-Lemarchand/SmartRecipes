package com.smartrecipes.wear.cooking

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.kitchen.CookingSession
import com.smartrecipes.shared.kitchen.KitchenEngine
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath
import com.smartrecipes.wear.R
import java.util.Date
import kotlinx.coroutines.delay

/**
 * Heure du décompte, propre à chaque minuteur affiché : seul ce minuteur se redessine chaque seconde,
 * et rien ne bat quand il est en pause ou l'application hors de l'écran.
 */
@Composable
private fun rememberNow(running: Boolean): State<Long> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(System.currentTimeMillis(), running, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                value = System.currentTimeMillis()
                delay(SECOND_MILLIS)
            } while (running)
        }
    }
}

@Composable
fun timerName(timer: KitchenTimer): String =
    timer.label ?: stringResource(com.smartrecipes.shared.R.string.kitchen_step, timer.stepNumber)

/** Rappel d'un minuteur sur une ligne (accueil, autre étape) : temps restant et libellé ; toucher ouvre la liste. */
@Composable
fun TimerChip(timer: KitchenTimer, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val now by rememberNow(timer.running)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(CircleShape)
            .background(colors.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            if (timer.running) Icons.Rounded.Timer else Icons.Rounded.Pause,
            contentDescription = stringResource(
                if (timer.running) R.string.watch_timer_status else R.string.watch_paused
            ),
            tint = colors.secondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            TimerMath.formatClock(timer.remainingSeconds(now)),
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TABULAR),
            color = colors.onSecondaryContainer
        )
        Text(
            timerName(timer),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Minuteur : anneau et grand décompte, puis pause / reprise, +1 min, arrêt. */
@Composable
fun TimerCard(timer: KitchenTimer, kitchen: KitchenEngine, modifier: Modifier = Modifier) {
    val now by rememberNow(timer.running)
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(colors.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            timerName(timer),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(
                progress = { 1f - timer.progress(now) },
                modifier = Modifier.size(34.dp),
                strokeWidth = 4.dp,
                colors = ProgressIndicatorDefaults.colors(
                    indicatorColor = if (timer.running) colors.secondary else colors.onSurfaceVariant
                )
            )
            Text(
                TimerMath.formatClock(timer.remainingSeconds(now)),
                style = MaterialTheme.typography.numeralSmall.copy(fontFeatureSettings = TABULAR),
                color = if (timer.running) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TimerButton(
                icon = if (timer.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                description = stringResource(if (timer.running) R.string.watch_pause else R.string.watch_resume_timer)
            ) { kitchen.toggleTimer(timer.id) }
            TimerButton(Icons.Rounded.Add, stringResource(R.string.watch_add_minute)) { kitchen.addMinute(timer.id) }
            TimerButton(Icons.Rounded.Close, stringResource(R.string.watch_stop_timer)) { kitchen.stopTimer(timer.id) }
        }
    }
}

/** Minuteur terminé : plein écran, quelle que soit la page, jusqu'à « +1 min » ou l'arrêt de l'alarme. */
@Composable
fun TimerAlert(timer: KitchenTimer, kitchen: KitchenEngine) {
    val colors = MaterialTheme.colorScheme
    BackHandler { kitchen.stopTimer(timer.id) }
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.errorContainer)
            // Retient les touchers : la page du dessous ne doit pas réagir.
            .clickable(interactionSource = null, indication = null) { }
            .padding(horizontal = 24.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Text(
            stringResource(R.string.watch_timer_done),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onErrorContainer,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            "${timerName(timer)} · ${timer.recipeTitle}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onErrorContainer,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            FilledTonalIconButton(onClick = { kitchen.addMinute(timer.id) }, modifier = Modifier.size(56.dp)) {
                Text("+1", style = MaterialTheme.typography.titleMedium)
            }
            TimerButton(
                Icons.Rounded.Check,
                stringResource(R.string.watch_stop_timer),
                size = 56,
                container = colors.error,
                content = colors.onError
            ) { kitchen.stopTimer(timer.id) }
        }
    }
}

/**
 * Cuisine en mode ambiant (poignet baissé) : fond noir, texte gris, rien qui bouge. Les minuteurs
 * donnent leur heure de fin, exacte sans rafraîchir l'écran.
 */
@Composable
fun AmbientCooking(session: CookingSession?, stepText: String?, timers: List<KitchenTimer>) {
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 26.dp, vertical = 34.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (session != null) {
                Text(
                    stringResource(
                        com.smartrecipes.shared.R.string.kitchen_step_of,
                        session.stepIndex + 1,
                        session.stepCount
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = AmbientSoft
                )
                Text(
                    stepText ?: session.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmbientInk,
                    textAlign = TextAlign.Center,
                    maxLines = if (timers.isEmpty()) 6 else 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            timers.sortedBy { it.endsAtMillis ?: Long.MAX_VALUE }.take(MAX_AMBIENT_TIMERS).forEach { timer ->
                val end = timer.endsAtMillis
                val line = if (end == null) {
                    stringResource(R.string.watch_paused)
                } else {
                    stringResource(R.string.watch_ends_at, DateFormat.getTimeFormat(context).format(Date(end)))
                }
                Text(
                    "${timerName(timer)} · $line",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmbientInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun TimerButton(
    icon: ImageVector,
    description: String,
    size: Int = 48,
    container: Color? = null,
    content: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(size.dp),
        colors = if (container == null) {
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        } else {
            IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content)
        }
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(24.dp))
    }
}

private const val SECOND_MILLIS = 1_000L
private const val MAX_AMBIENT_TIMERS = 2
private const val TABULAR = "tnum"
private val AmbientInk = Color(0xFFBDB8AE)
private val AmbientSoft = Color(0xFF8D887E)
