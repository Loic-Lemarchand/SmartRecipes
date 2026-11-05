package com.smartrecipes.wear.cooking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.wearcooking.WearCookingCommand
import com.smartrecipes.shared.wearcooking.WearCookingCommand.Action
import com.smartrecipes.shared.wearcooking.WearCookingState
import com.smartrecipes.shared.wearcooking.WearTimer
import kotlinx.coroutines.delay

private const val TICK_MILLIS = 500L
private const val SECONDS_PER_MINUTE = 60

/** « 04:59 », « 1:05:00 ». */
fun formatClock(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / SECONDS_PER_MINUTE
    val s = seconds % SECONDS_PER_MINUTE
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/**
 * Mode cuisine sur la montre : étape en cours (texte, ingrédients), minuteurs avec décompte,
 * étape précédente / suivante. Tout est piloté par le téléphone : chaque bouton envoie une
 * commande, le téléphone republie l'état.
 */
@Composable
fun WatchCookingScreen(state: WearCookingState, onCommand: (WearCookingCommand) -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.timers) {
        while (state.timers.any { it.running }) {
            now = System.currentTimeMillis()
            delay(TICK_MILLIS)
        }
        now = System.currentTimeMillis()
    }
    val listState = rememberTransformingLazyColumnState()
    val stepTimer = state.timers.firstOrNull { it.stepIndex == state.stepIndex }

    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state.stepCount > 0) {
                item {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            state.title,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Étape ${state.stepIndex + 1} sur ${state.stepCount}",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().semantics { heading() }
                        )
                    }
                }
                item {
                    Text(
                        state.stepText,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                state.stepIngredients.forEach { ingredient ->
                    item {
                        Text(
                            "• $ingredient",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (stepTimer == null && state.stepTimerSeconds != null) {
                    item {
                        Button(
                            onClick = { onCommand(WearCookingCommand(Action.START_TIMER)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Minuteur ${formatClock(state.stepTimerSeconds ?: 0)}")
                        }
                    }
                }
            } else {
                item {
                    Text(
                        "Minuteurs en cours",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            state.timers.forEach { timer -> item { TimerCard(timer, now, onCommand) } }
            if (state.stepCount > 0) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = { onCommand(WearCookingCommand(Action.PREVIOUS)) },
                            enabled = state.stepIndex > 0,
                            modifier = Modifier.weight(1f)
                        ) { Text("Préc.") }
                        Button(
                            onClick = { onCommand(WearCookingCommand(Action.NEXT)) },
                            enabled = state.stepIndex < state.stepCount - 1,
                            modifier = Modifier.weight(1f)
                        ) { Text("Suiv.") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerCard(timer: WearTimer, now: Long, onCommand: (WearCookingCommand) -> Unit) {
    val remaining = timer.remainingSeconds(now)
    val finished = timer.running && remaining == 0
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "${timer.label} · ${if (finished) "Terminé !" else formatClock(remaining)}",
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!finished) {
                FilledTonalButton(
                    onClick = { onCommand(WearCookingCommand(Action.TOGGLE_TIMER, timer.id)) },
                    modifier = Modifier.weight(1f)
                ) { Text(if (timer.running) "Pause" else "Go") }
            }
            FilledTonalButton(
                onClick = { onCommand(WearCookingCommand(Action.ADD_MINUTE, timer.id)) },
                modifier = Modifier.weight(1f)
            ) { Text("+1") }
            FilledTonalButton(
                onClick = { onCommand(WearCookingCommand(Action.STOP_TIMER, timer.id)) },
                modifier = Modifier.weight(1f)
            ) { Text("Stop") }
        }
    }
}
