package com.smartrecipes.mobile.community

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.community.AdminReport

private val REASON_LABELS = mapOf(
    "COPYRIGHT" to "droits d’auteur",
    "INAPPROPRIATE" to "inapproprié",
    "DANGEROUS" to "dangereux",
    "SPAM" to "spam",
    "OTHER" to "autre"
)

/** Administration de la communauté : signalements, masquer / rétablir, changer de plat. */
@Composable
fun AdminScreen(
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AdminViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }
    var moving by remember { mutableStateOf<AdminReport?>(null) }

    Scaffold(modifier = modifier, contentWindowInsets = WindowInsets(0), snackbarHost = {
        SnackbarHost(snackbar)
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
            ScreenHeader(title = "Administration", subtitle = "Signalements et recettes masquées", onBack = onBack)
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading && state.reports.isEmpty() -> CircularProgressIndicator(
                        Modifier.align(Alignment.Center)
                    )
                    state.error != null -> ErrorState(state.error!!, onRetry = viewModel::load)
                    state.reports.isEmpty() -> EmptyState(
                        icon = Icons.Outlined.Shield,
                        title = "Rien à traiter",
                        message = "Aucun signalement ouvert ni recette masquée.",
                        modifier = Modifier.padding(top = 24.dp)
                    )
                    else -> LazyColumn(
                        contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.reports, key = { it.variantId.toString() }) { report ->
                            ReportCard(
                                report = report,
                                busy = report.variantId in state.busy,
                                onOpen = { onOpenRecipe(report.variantId.toString()) },
                                onHide = { viewModel.setHidden(report.variantId, !report.hidden) },
                                onMove = { moving = report }
                            )
                        }
                    }
                }
            }
        }
    }

    moving?.let { report ->
        MoveDialog(
            current = report.familyTitle,
            onConfirm = { title ->
                moving = null
                viewModel.move(report.variantId, title)
            },
            onDismiss = { moving = null }
        )
    }
}

@Composable
private fun ReportCard(report: AdminReport, busy: Boolean, onOpen: () -> Unit, onHide: () -> Unit, onMove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (report.hidden) colors.error else colors.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(report.title, style = MaterialTheme.typography.titleSmall)
            Text(
                "Plat « ${report.familyTitle} » · ${authorLabel(report.authorPseudo)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            val reasons = report.reasons.mapNotNull { REASON_LABELS[it] }.joinToString(", ")
            val count = if (report.openReports > 0) {
                "${report.openReports} signalement(s) ouvert(s)"
            } else {
                "Aucun signalement ouvert"
            }
            Text(
                listOf(
                    if (report.hidden) "Masquée" else null,
                    count,
                    reasons.ifEmpty { null }
                ).filterNotNull().joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = if (report.hidden) colors.error else colors.onSurface
            )
            report.lastNote?.let {
                Text(
                    "« $it »",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) {
                    AiSpinner(size = 20.dp)
                } else {
                    TextButton(onClick = onHide) { Text(if (report.hidden) "Rétablir" else "Masquer") }
                    TextButton(onClick = onMove) { Text("Changer de plat") }
                }
            }
        }
    }
}

@Composable
private fun MoveDialog(current: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Changer de plat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Nom générique du plat (un plat existant du même nom est réutilisé).",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = title, onValueChange = { title = it.take(MAX_TITLE) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title) }, enabled = title.isNotBlank() && title.trim() != current) {
                Text("Déplacer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

private const val MAX_TITLE = 80
