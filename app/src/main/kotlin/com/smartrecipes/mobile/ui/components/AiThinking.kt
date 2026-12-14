package com.smartrecipes.mobile.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import kotlinx.coroutines.delay

object AiThinkingTestTags {
    const val ROOT = "ai_thinking"
}

private const val MESSAGE_MILLIS = 2_600L
private const val SECOND_MILLIS = 1_000L
private const val SPIN_MILLIS = 1_400
private const val PULSE_MILLIS = 900
private const val FULL_TURN = 360f

/**
 * « L'IA travaille » : anneau en dégradé qui tourne autour d'une étincelle qui pulse, messages qui
 * se relaient ([messages], un toutes les ~2,6 s) et secondes écoulées. Pour toute attente d'une
 * réponse de l'IA (photo du frigo, illustration…), afin qu'on voie que quelque chose se passe.
 */
@Composable
fun AiThinking(messages: List<String>, modifier: Modifier = Modifier, size: Dp = 76.dp, showElapsed: Boolean = true) {
    var index by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(messages) {
        while (true) {
            delay(MESSAGE_MILLIS)
            if (messages.size > 1) index = (index + 1) % messages.size
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(SECOND_MILLIS)
            seconds++
        }
    }
    Column(
        modifier.testTag(AiThinkingTestTags.ROOT),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AiSpinner(size)
        AnimatedContent(
            targetState = messages.getOrElse(index) { "" },
            transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(400)) },
            label = "ai_message"
        ) { text ->
            Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        }
        if (showElapsed && seconds >= 2) {
            Text(
                "$seconds s",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Anneau tournant et étincelle qui pulse, seuls (pour une petite place). */
@Composable
fun AiSpinner(size: Dp = 76.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "ai")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = FULL_TURN,
        animationSpec = infiniteRepeatable(tween(SPIN_MILLIS, easing = LinearEasing)),
        label = "ai_angle"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(PULSE_MILLIS), RepeatMode.Reverse),
        label = "ai_pulse"
    )
    val colors = MaterialTheme.colorScheme
    val ring = listOf(colors.primary.copy(alpha = 0f), colors.primary, colors.tertiary, colors.primary.copy(alpha = 0f))
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.toPx() * 0.08f
            rotate(angle) {
                drawArc(
                    brush = Brush.sweepGradient(ring, center = center),
                    startAngle = 0f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(this.size.width - stroke, this.size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = stringResource(R.string.ai_working),
            tint = colors.primary,
            modifier = Modifier.size(size * 0.42f).scale(pulse)
        )
    }
}
