package com.smartrecipes.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.smartrecipes.shared.i18n.UiText

private val LocalRowTransformation = compositionLocalOf<TransformationSpec> { error("Hors d'une WatchList") }

/**
 * Écran défilant à la couronne, commun à toutes les pages : les lignes se resserrent aux bords de
 * l'écran rond. [edgeButton] : action principale, posée contre le bas de l'écran.
 */
@Composable
fun WatchList(edgeButton: (@Composable BoxScope.() -> Unit)? = null, content: TransformingLazyColumnScope.() -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    CompositionLocalProvider(LocalRowTransformation provides rememberTransformationSpec()) {
        if (edgeButton == null) {
            ScreenScaffold(scrollState = listState) { padding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                    content = content
                )
            }
        } else {
            ScreenScaffold(scrollState = listState, edgeButton = edgeButton) { padding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                    content = content
                )
            }
        }
    }
}

/** À poser sur une ligne qui a un fond, avec [rowSurface] : pleine largeur, hauteur resserrée aux bords. */
@Composable
fun TransformingLazyColumnItemScope.rowModifier(): Modifier =
    Modifier.fillMaxWidth().transformedHeight(this, LocalRowTransformation.current)

@Composable
fun TransformingLazyColumnItemScope.rowSurface(): SurfaceTransformation =
    SurfaceTransformation(LocalRowTransformation.current)

fun TransformingLazyColumnScope.header(text: UiText, key: Any? = null) = item(key = key, contentType = "header") {
    ListHeader(modifier = rowModifier(), transformation = rowSurface()) {
        Text(text.asString(), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

fun TransformingLazyColumnScope.note(text: UiText) = item(contentType = "note") {
    Text(
        text.asString(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
    )
}

/** Ligne touchable : icône, libellé, précision. [primary] : action mise en avant. */
@Composable
fun TransformingLazyColumnItemScope.RowButton(
    label: String,
    onClick: () -> Unit,
    secondary: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    primary: Boolean = false
) {
    Button(
        onClick = onClick,
        modifier = rowModifier(),
        colors = if (primary) {
            ButtonDefaults.buttonColors()
        } else {
            ButtonDefaults.filledTonalButtonColors(iconColor = iconTint)
        },
        icon = icon?.let { { Icon(it, contentDescription = null) } },
        secondaryLabel = secondary?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        transformation = rowSurface(),
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    )
}

/** Avancement de la recette : un segment par étape (décoratif, l'étape est écrite à côté). */
@Composable
fun StepSegments(step: Int, count: Int, modifier: Modifier = Modifier) {
    if (count !in 2..MAX_SEGMENTS) return
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        repeat(count) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(if (index <= step) colors.primary else colors.outlineVariant, CircleShape)
            )
        }
    }
}

private const val MAX_SEGMENTS = 14
