package com.smartrecipes.mobile.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme

// Refonte de l'interface (2026-12-13) : petites briques partagées pour un rendu plus vivant
// (enfoncement au toucher, pastilles posées sur les photos, dégradés de lisibilité, titres de section).

/** Échelle d'un élément pressé : il s'enfonce un peu, puis revient avec un ressort doux. */
@Composable
fun pressScale(interactionSource: InteractionSource): State<Float> {
    val pressed = interactionSource.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed.value) PRESSED_SCALE else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pressScale"
    )
}

/** Ce que [pressScale] rend sur un calque : seul le dessin est mis à l'échelle, sans recomposition. */
fun Modifier.scaledBy(scale: State<Float>, shape: Shape = RectangleShape, clip: Boolean = false): Modifier =
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        this.shape = shape
        this.clip = clip
    }

/**
 * Toucher et appui long d'une carte, avec l'effet d'enfoncement de [pressScale] et l'onde découpée
 * à la forme [shape] (qui découpe aussi le contenu).
 */
@Composable
fun Modifier.springyClickable(
    shape: Shape,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    return this
        .scaledBy(scale, shape, clip = true)
        .combinedClickable(
            interactionSource = interaction,
            indication = ripple(),
            onClickLabel = onClickLabel,
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/** Pastille lisible posée sur une photo : durée d'une recette, nombre de portions. */
@Composable
fun GlassPill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val brand = SmartRecipesTheme.brand
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(brand.glass)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(13.dp), tint = brand.onGlass) }
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = brand.onGlass,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Dégradé sombre en haut d'une photo, pour que les boutons posés dessus restent lisibles. */
@Composable
fun BoxScope.TopScrim(modifier: Modifier = Modifier, height: Dp = 128.dp) {
    Box(
        modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(height)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.38f), Color.Transparent)))
    )
}

/** Titre de section (« Ce soir ? », « Ingrédients ») avec une action facultative à droite. */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) { Text(action, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

private const val PRESSED_SCALE = 0.96f
