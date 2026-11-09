package com.smartrecipes.mobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import kotlin.math.PI
import kotlin.math.sin

/**
 * Marmite animée : couvercle qui sautille, vapeur qui monte en ondulant, bulles au bord.
 * Affichée pour une recette « en cuisson » (analyse par l'IA en cours).
 */
@Composable
fun CookingPot(modifier: Modifier = Modifier, size: Dp = 96.dp, potColor: Color = SmartRecipesTheme.brand.accent) {
    val transition = rememberInfiniteTransition(label = "pot")
    val steam by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2_400, easing = LinearEasing)),
        label = "steam"
    )
    val lid by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 420), RepeatMode.Reverse),
        label = "lid"
    )
    val steamColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lidColor = MaterialTheme.colorScheme.onSurface
    val description = stringResource(R.string.job_cooking_dots)
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        drawSteam(steam, steamColor)
        drawPot(potColor, lidColor, lid)
    }
}

/** Trois volutes décalées qui montent, ondulent et s'estompent. */
private fun DrawScope.drawSteam(progress: Float, color: Color) {
    val w = size.width
    val h = size.height
    for (i in 0 until 3) {
        val phase = (progress + i / 3f) % 1f
        val x0 = w * (0.36f + i * 0.14f)
        val bottom = h * 0.42f
        val rise = h * 0.36f * phase
        val path = Path()
        val steps = 12
        for (s in 0..steps) {
            val t = s / steps.toFloat()
            val y = bottom - rise - t * h * 0.16f
            val x = x0 + sin((t * 2f + phase * 2f) * PI).toFloat() * w * 0.035f
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val alpha = (1f - phase) * 0.75f
        drawPath(path, color.copy(alpha = alpha), style = Stroke(width = w * 0.035f, cap = StrokeCap.Round))
    }
}

/** Corps de la marmite, anses, couvercle soulevé par [lidLift] (0..1), bulles au bord. */
private fun DrawScope.drawPot(potColor: Color, lidColor: Color, lidLift: Float) {
    val w = size.width
    val h = size.height
    val bodyTop = h * 0.56f
    val bodyHeight = h * 0.34f
    val bodyLeft = w * 0.2f
    val bodyWidth = w * 0.6f
    // Anses
    drawRoundRect(
        potColor,
        topLeft = Offset(w * 0.12f, bodyTop + bodyHeight * 0.18f),
        size = Size(w * 0.76f, bodyHeight * 0.16f),
        cornerRadius = CornerRadius(w * 0.05f)
    )
    // Corps
    drawRoundRect(
        potColor,
        topLeft = Offset(bodyLeft, bodyTop),
        size = Size(bodyWidth, bodyHeight),
        cornerRadius = CornerRadius(w * 0.08f)
    )
    // Reflet
    drawRoundRect(
        Color.White.copy(alpha = 0.22f),
        topLeft = Offset(bodyLeft + bodyWidth * 0.1f, bodyTop + bodyHeight * 0.18f),
        size = Size(bodyWidth * 0.12f, bodyHeight * 0.5f),
        cornerRadius = CornerRadius(w * 0.03f)
    )
    // Bulles au bord, qui gonflent quand le couvercle se soulève
    for (i in 0 until 3) {
        val radius = w * (0.022f + 0.012f * lidLift * ((i + 1) % 2 + 0.5f))
        drawCircle(potColor.copy(alpha = 0.55f), radius, Offset(w * (0.33f + i * 0.17f), bodyTop - radius * 0.4f))
    }
    // Couvercle et bouton
    val lift = h * 0.05f * lidLift
    val tilt = w * 0.02f * lidLift
    drawRoundRect(
        lidColor,
        topLeft = Offset(w * 0.18f + tilt, bodyTop - h * 0.07f - lift),
        size = Size(w * 0.64f, h * 0.06f),
        cornerRadius = CornerRadius(w * 0.03f)
    )
    drawRoundRect(
        lidColor,
        topLeft = Offset(w * 0.45f + tilt, bodyTop - h * 0.12f - lift),
        size = Size(w * 0.1f, h * 0.06f),
        cornerRadius = CornerRadius(w * 0.03f)
    )
}
