package com.smartrecipes.mobile.community

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.safety.AiReport
import com.smartrecipes.mobile.safety.SafetyRepository
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.community.AdminReport

private val REASON_LABELS = mapOf(
    "COPYRIGHT" to R.string.admin_reason_copyright,
    "INAPPROPRIATE" to R.string.admin_reason_inappropriate,
    "DANGEROUS" to R.string.admin_reason_dangerous,
    "SPAM" to R.string.admin_reason_spam,
    "OTHER" to R.string.admin_reason_other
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
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }
    var moving by remember { mutableStateOf<AdminReport?>(null) }
    var suspending by remember { mutableStateOf<AdminReport?>(null) }

    Scaffold(modifier = modifier, contentWindowInsets = WindowInsets(0), snackbarHost = {
        SnackbarHost(snackbar)
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
            ScreenHeader(
                title = stringResource(R.string.account_admin),
                subtitle = stringResource(R.string.admin_subtitle),
                onBack = onBack
            )
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading && state.reports.isEmpty() -> CircularProgressIndicator(
                        Modifier.align(Alignment.Center)
                    )
                    state.error != null -> ErrorState(state.error!!, onRetry = viewModel::load)
                    state.reports.isEmpty() && state.aiReports.isNullOrEmpty() -> EmptyState(
                        icon = Icons.Outlined.Shield,
                        title = stringResource(R.string.admin_empty),
                        message = stringResource(R.string.admin_empty_detail),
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
                                onMove = { moving = report },
                                onSuspend = { suspending = report }
                            )
                        }
                        aiReportItems(state.aiReports, viewModel::closeAiReport)
                    }
                }
            }
        }
    }

    suspending?.let { report ->
        AlertDialog(
            onDismissRequest = { suspending = null },
            title = { Text(stringResource(R.string.admin_suspend)) },
            text = { Text(stringResource(R.string.admin_suspend_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    suspending = null
                    viewModel.suspendAuthor(report.variantId)
                }) { Text(stringResource(R.string.admin_suspend), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { suspending = null }) { Text(stringResource(R.string.cancel)) } }
        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportCard(
    report: AdminReport,
    busy: Boolean,
    onOpen: () -> Unit,
    onHide: () -> Unit,
    onMove: () -> Unit,
    onSuspend: () -> Unit
) {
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
                stringResource(R.string.public_dish, report.familyTitle) + " · " + authorLabel(report.authorPseudo),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            val reasons = report.reasons.mapNotNull { REASON_LABELS[it] }.map { stringResource(it) }.joinToString(", ")
            val count = if (report.openReports > 0) {
                pluralStringResource(R.plurals.admin_open_reports, report.openReports, report.openReports)
            } else {
                stringResource(R.string.admin_no_open_reports)
            }
            val hiddenLabel = stringResource(R.string.public_status_hidden)
            Text(
                listOf(
                    if (report.hidden) hiddenLabel else null,
                    count,
                    reasons.ifEmpty { null }
                ).filterNotNull().joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = if (report.hidden) colors.error else colors.onSurface
            )
            report.lastNote?.let {
                Text(
                    stringResource(R.string.quoted, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            // FlowRow : les trois actions ne tiennent pas sur une ligne d’un téléphone.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (busy) {
                    AiSpinner(size = 20.dp)
                } else {
                    TextButton(onClick = onHide) {
                        Text(stringResource(if (report.hidden) R.string.admin_restore else R.string.admin_hide))
                    }
                    TextButton(onClick = onMove) { Text(stringResource(R.string.admin_move)) }
                    if (report.authorPseudo != null) {
                        TextButton(onClick = onSuspend) {
                            Text(stringResource(R.string.admin_suspend), color = colors.error)
                        }
                    }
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
        title = { Text(stringResource(R.string.admin_move)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.admin_move_hint),
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = title, onValueChange = { title = it.take(MAX_TITLE) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title) }, enabled = title.isNotBlank() && title.trim() != current) {
                Text(stringResource(R.string.admin_move_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

private const val MAX_TITLE = 80

/** Résultats de l'IA signalés par les utilisateurs (règle Google Play) : lire puis marquer « Traité ». */
private fun androidx.compose.foundation.lazy.LazyListScope.aiReportItems(
    reports: List<AiReport>?,
    onClose: (String) -> Unit
) {
    if (reports == null) return
    item {
        Text(
            stringResource(R.string.admin_ai_reports),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
    if (reports.isEmpty()) {
        item {
            Text(
                stringResource(R.string.admin_ai_reports_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    items(reports, key = { "ai-${it.id}" }) { report ->
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${report.kind} · ${report.reason} · ${SafetyRepository.shortDate(report.createdAt)}",
                    style = MaterialTheme.typography.labelMedium
                )
                report.excerpt?.let {
                    Text(it.take(EXCERPT_SHOWN), style = MaterialTheme.typography.bodySmall)
                }
                report.note?.let {
                    Text(
                        stringResource(R.string.quoted, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { onClose(report.id) }) { Text(stringResource(R.string.admin_ai_close)) }
            }
        }
    }
}

private const val EXCERPT_SHOWN = 400
