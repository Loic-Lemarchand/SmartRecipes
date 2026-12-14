package com.smartrecipes.mobile.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton

/** Raisons d'un refus (community.md §3.2). */
private val REJECT_REASONS = listOf(
    "QUANTITIES" to R.string.review_reason_quantities,
    "MISSING_STEP" to R.string.review_reason_missing_step,
    "DUPLICATE" to R.string.review_reason_duplicate,
    "NOT_A_RECIPE" to R.string.review_reason_not_recipe,
    "INAPPROPRIATE" to R.string.review_reason_inappropriate
)

/** « À vérifier » : une recette à la fois, l'auteur n'est pas montré. */
@Composable
fun ReviewScreen(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: ReviewViewModel = hiltViewModel()) {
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
    var rejecting by rememberSaveable { mutableStateOf(false) }
    val item = state.current

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (item != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(
                            horizontal = ScreenPadding,
                            vertical = 12.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.review_question),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton(
                                stringResource(R.string.no),
                                onClick = { rejecting = true },
                                enabled = !state.submitting
                            )
                            PrimaryButton(
                                stringResource(R.string.review_yes),
                                onClick = { viewModel.answer(approve = true) },
                                loading = state.submitting,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TextButton(
                            onClick = viewModel::skip,
                            enabled = !state.submitting
                        ) { Text(stringResource(R.string.skip)) }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
            val progress = if (state.reviewed > 0) {
                pluralStringResource(R.plurals.review_done, state.reviewed, state.reviewed)
            } else {
                stringResource(R.string.review_help)
            }
            ScreenHeader(title = stringResource(R.string.review_title), subtitle = progress, onBack = onBack)
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading && item == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.error != null && item == null -> ErrorState(state.error!!, onRetry = viewModel::load)
                    item == null -> EmptyState(
                        icon = Icons.AutoMirrored.Rounded.FactCheck,
                        title = stringResource(R.string.review_empty),
                        message = stringResource(R.string.review_empty_detail),
                        modifier = Modifier.padding(top = 24.dp)
                    )
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        item {
                            Column(
                                Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RecipeThumb(
                                    seed = item.variantId.toString(),
                                    imagePath = communityImage(item.imagePath ?: item.content.thumbPath),
                                    iconSize = 48.dp,
                                    modifier = Modifier.fillMaxWidth().height(180.dp)
                                )
                                Text(
                                    stringResource(R.string.review_dish_version, item.familyTitle, item.versionNumber),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(item.content.title, style = MaterialTheme.typography.headlineSmall)
                                val positive = item.approveCount.let {
                                    pluralStringResource(
                                        R.plurals.review_positive,
                                        it,
                                        it
                                    )
                                }
                                val negative = item.rejectCount.let {
                                    pluralStringResource(
                                        R.plurals.review_negative,
                                        it,
                                        it
                                    )
                                }
                                Text(
                                    "$positive · $negative",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        publicContentItems(item.content)
                    }
                }
            }
        }
    }

    if (rejecting) {
        RejectDialog(
            onConfirm = { reasons ->
                rejecting = false
                viewModel.answer(approve = false, reasons = reasons)
            },
            onDismiss = { rejecting = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RejectDialog(onConfirm: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.review_what_wrong)) },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                REJECT_REASONS.forEach { (code, label) ->
                    FilterChip(
                        selected = code in selected,
                        onClick = { selected = if (code in selected) selected - code else selected + code },
                        label = { Text(stringResource(label)) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected) },
                enabled = selected.isNotEmpty()
            ) { Text(stringResource(R.string.send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
