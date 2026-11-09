package com.smartrecipes.mobile.safety

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface SafetyEntryPoint {
    fun safety(): SafetyRepository
}

/**
 * Bouton « Signaler ce résultat » sous un contenu produit par l'IA (règle Google Play sur le
 * contenu généré par l'IA) : raison, précision facultative, envoi à l'administrateur.
 */
@Composable
fun ReportAiButton(kind: AiResultKind, excerpt: String?, recipeId: UUID? = null, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = modifier) {
        Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
        Text(stringResource(R.string.ai_report), style = MaterialTheme.typography.labelMedium)
    }
    if (open) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val safety = EntryPointAccessors.fromApplication(context, SafetyEntryPoint::class.java).safety()
        AiReportDialog(
            onSend = { reason, note ->
                open = false
                scope.launch {
                    val sent = safety.reportAi(kind, reason, recipeId, excerpt, note)
                    Toast.makeText(
                        context,
                        if (sent) R.string.ai_report_sent else R.string.ai_report_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDismiss = { open = false }
        )
    }
}

@Composable
private fun AiReportDialog(onSend: (AiReportReason, String?) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf<AiReportReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    val labels = listOf(
        AiReportReason.OFFENSIVE to stringResource(R.string.ai_report_offensive),
        AiReportReason.DANGEROUS to stringResource(R.string.ai_report_dangerous),
        AiReportReason.WRONG to stringResource(R.string.ai_report_wrong),
        AiReportReason.OTHER to stringResource(R.string.ai_report_other)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_report_title)) },
        text = {
            Column {
                labels.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(reason == value, role = Role.RadioButton) { reason = value },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = reason == value, onClick = null)
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(MAX_NOTE) },
                    label = { Text(stringResource(R.string.ai_report_note)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { reason?.let { onSend(it, note.ifBlank { null }) } }, enabled = reason != null) {
                Text(stringResource(R.string.ai_report_send))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

private const val MAX_NOTE = 500
