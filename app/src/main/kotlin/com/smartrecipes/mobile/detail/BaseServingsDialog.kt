package com.smartrecipes.mobile.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R

private const val DEFAULT_BASE_SERVINGS = 4
private const val MAX_BASE_SERVINGS = 50

/**
 * « Pour combien de personnes ? » : une recette importée sans nombre de personnes n'affichait pas de
 * sélecteur de portions (signalé le 2026-12-19). Le nombre choisi est enregistré avec la recette ;
 * ensuite les quantités s'ajustent comme pour les autres.
 */
@Composable
internal fun BaseServingsDialog(onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var count by rememberSaveable { mutableIntStateOf(DEFAULT_BASE_SERVINGS) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_base_servings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.detail_base_servings_detail), style = MaterialTheme.typography.bodyMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalIconButton(onClick = { count = (count - 1).coerceAtLeast(1) }, enabled = count > 1) {
                        Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.detail_fewer_servings))
                    }
                    Text(
                        pluralStringResource(R.plurals.servings_long, count, count),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 110.dp)
                    )
                    FilledTonalIconButton(
                        onClick = { count = (count + 1).coerceAtMost(MAX_BASE_SERVINGS) },
                        enabled = count < MAX_BASE_SERVINGS
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.detail_more_servings))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(count) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
