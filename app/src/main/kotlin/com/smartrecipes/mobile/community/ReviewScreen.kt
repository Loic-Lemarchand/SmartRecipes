package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.HintCard
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionHeader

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
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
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
                                enabled = !state.submitting,
                                modifier = Modifier.weight(1f)
                            )
                            PrimaryButton(
                                stringResource(R.string.review_yes),
                                onClick = { viewModel.answer(approve = true) },
                                loading = state.submitting,
                                icon = Icons.Rounded.Check,
                                modifier = Modifier.weight(2f)
                            )
                        }
                        TextButton(
                            onClick = viewModel::skip,
                            enabled = !state.submitting,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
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
                    else -> LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Explication masquable, puis trois parties nettement séparées (retour du
                        // propriétaire, 2026-12-14) : la recette, les avis déjà donnés, son contenu.
                        item {
                            HintCard(
                                key = "review_intro",
                                title = stringResource(R.string.review_hint_title),
                                text = stringResource(R.string.review_hint_text),
                                points = listOf(
                                    stringResource(R.string.review_hint_quantities),
                                    stringResource(R.string.review_hint_steps),
                                    stringResource(R.string.review_hint_safety),
                                    stringResource(R.string.review_hint_answer)
                                ),
                                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
                            )
                        }
                        item {
                            Column(
                                Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SectionHeader(stringResource(R.string.review_section_recipe))
                                RecipeThumb(
                                    seed = item.variantId.toString(),
                                    imagePath = communityImage(item.imagePath ?: item.content.thumbPath),
                                    iconSize = 48.dp,
                                    cornerRadius = 22.dp,
                                    modifier = Modifier.fillMaxWidth().height(200.dp)
                                )
                                Text(
                                    stringResource(R.string.review_dish_version, item.familyTitle, item.versionNumber),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(item.content.title, style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                        item {
                            Column(
                                Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                SectionHeader(
                                    stringResource(R.string.review_section_votes),
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                                val approve = item.approveCount
                                val reject = item.rejectCount
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    VoteCount(
                                        pluralStringResource(R.plurals.review_positive, approve, approve),
                                        positive = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    VoteCount(
                                        pluralStringResource(R.plurals.review_negative, reject, reject),
                                        positive = false,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        item {
                            Column(
                                Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                SectionHeader(
                                    stringResource(R.string.review_section_content),
                                    modifier = Modifier.padding(top = 8.dp)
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

/** Nombre d'avis favorables ou défavorables, dans une pastille verte ou rouge. */
@Composable
private fun VoteCount(text: String, positive: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (positive) colors.primaryContainer else colors.errorContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (positive) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbDown,
            contentDescription = null,
            tint = if (positive) colors.onPrimaryContainer else colors.onErrorContainer,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (positive) colors.onPrimaryContainer else colors.onErrorContainer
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
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.review_reject_detail),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
