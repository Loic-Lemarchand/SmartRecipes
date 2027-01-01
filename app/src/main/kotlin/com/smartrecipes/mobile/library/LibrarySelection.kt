package com.smartrecipes.mobile.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.config.FeatureFlags

/**
 * Vignette d'une recette de la bibliothèque, cochable en mode sélection ([selected] non nul) :
 * pastille en haut à gauche, contour de la couleur principale une fois cochée.
 */
@Composable
internal fun SelectableThumb(
    selected: Boolean?,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val primary = MaterialTheme.colorScheme.primary
    Box(modifier.clip(shape)) {
        content()
        if (selected == true) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(primary.copy(alpha = 0.18f))
                    .border(BorderStroke(3.dp, primary), shape)
            )
        }
        if (selected != null) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) primary else Color.Black.copy(alpha = 0.28f))
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.selected),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/** En-tête du mode sélection : fermer, nombre de recettes cochées, « Tout ». */
@Composable
internal fun SelectionHeader(count: Int, allSelected: Boolean, onClose: () -> Unit, onToggleAll: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircleIconButton(
            Icons.Rounded.Close,
            contentDescription = stringResource(R.string.selection_exit),
            onClick = onClose
        )
        Text(
            when (count) {
                0 -> stringResource(R.string.selection_hint)
                else -> pluralStringResource(R.plurals.selection_count, count, count)
            },
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onToggleAll) {
            Text(stringResource(if (allSelected) R.string.select_none else R.string.select_all))
        }
    }
}

/** Barre d'actions de la sélection, en bas de l'écran. */
@Composable
internal fun SelectionActions(
    enabled: Boolean,
    exporting: Boolean,
    onDelete: () -> Unit,
    onPin: () -> Unit,
    onPublish: () -> Unit,
    onExport: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ActionButton(
                Icons.Outlined.DeleteOutline,
                stringResource(R.string.delete),
                MaterialTheme.colorScheme.error,
                enabled = enabled,
                onClick = onDelete
            )
            ActionButton(
                Icons.Outlined.PushPin,
                stringResource(R.string.pinned_pin),
                MaterialTheme.colorScheme.onSurface,
                enabled = enabled,
                onClick = onPin
            )
            if (FeatureFlags.COMMUNITY_IN_APP) {
                ActionButton(
                    Icons.Outlined.Groups,
                    stringResource(R.string.publish),
                    MaterialTheme.colorScheme.onSurface,
                    enabled = enabled,
                    onClick = onPublish
                )
            }
            ActionButton(
                Icons.Rounded.IosShare,
                stringResource(R.string.export),
                MaterialTheme.colorScheme.onSurface,
                enabled = enabled && !exporting,
                loading = exporting,
                onClick = onExport
            )
        }
    }
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    color: Color,
    enabled: Boolean,
    loading: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (enabled) color else MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA)
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 56.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
        }
    }
}

private const val DISABLED_ALPHA = 0.38f

@Composable
internal fun DeleteRecipesDialog(count: Int, deleting: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
        title = {
            Text(
                if (count == 1) {
                    stringResource(R.string.delete_recipe_title)
                } else {
                    pluralStringResource(R.plurals.delete_recipes_title, count, count)
                }
            )
        },
        text = {
            Text(
                stringResource(R.string.delete_recipes_detail)
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !deleting) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !deleting
            ) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** Publication des recettes choisies, une à une (relecture de l'IA pour chacune). */
@Composable
internal fun PublishProgressDialog(progress: BulkPublishing, onStop: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        icon = { Icon(Icons.Outlined.Groups, contentDescription = null) },
        title = { Text(stringResource(R.string.bulk_publish_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${progress.done + 1} / ${progress.total} · ${progress.current.orEmpty()}")
                LinearProgressIndicator(
                    progress = { (progress.done + 0.5f) / progress.total },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.bulk_publish_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onStop, enabled = !progress.stopping) {
                Text(stringResource(if (progress.stopping) R.string.bulk_publish_stopping else R.string.stop))
            }
        }
    )
}

/** Bilan : une ligne par recette (publiée, en attente, refusée, non envoyée). */
@Composable
internal fun PublishReportDialog(lines: List<PublishLine>, onDismiss: () -> Unit) {
    val sent = lines.count { it.ok }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (sent == lines.size) {
                    stringResource(R.string.bulk_publish_done)
                } else {
                    stringResource(R.string.bulk_publish_partial, sent, lines.size)
                }
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                lines.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            if (line.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (line.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(line.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                line.message.asString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}
