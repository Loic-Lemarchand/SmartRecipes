package com.smartrecipes.mobile.community

import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.HintCard
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.pressScale
import com.smartrecipes.mobile.ui.components.scaledBy

/** Raisons d'un refus (community.md §3.2). */
private val REJECT_REASONS = listOf(
    "QUANTITIES" to R.string.review_reason_quantities,
    "MISSING_STEP" to R.string.review_reason_missing_step,
    "DUPLICATE" to R.string.review_reason_duplicate,
    "NOT_A_RECIPE" to R.string.review_reason_not_recipe,
    "INAPPROPRIATE" to R.string.review_reason_inappropriate
)

/**
 * « À vérifier » : une recette à la fois, l'auteur n'est pas montré. Refonte du 2026-12-19 (revue
 * utilisateur) : la recette seule, sans les avis déjà donnés (on lit au lieu de suivre la foule), et
 * « Oui » / « Non » de même poids, côte à côte.
 */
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
                AnswerBar(
                    submitting = state.submitting,
                    onNo = { rejecting = true },
                    onYes = { viewModel.answer(approve = true) },
                    onSkip = viewModel::skip
                )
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
                    state.loading && item == null ->
                        AiSpinner(size = 48.dp, modifier = Modifier.align(Alignment.Center))
                    state.error != null && item == null -> ErrorState(state.error!!, onRetry = viewModel::load)
                    item == null -> EmptyState(
                        icon = Icons.AutoMirrored.Rounded.FactCheck,
                        title = stringResource(R.string.review_empty),
                        message = stringResource(R.string.review_empty_detail),
                        modifier = Modifier.padding(top = 24.dp)
                    )
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        item(key = "hint") {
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
                        item(key = "recipe_${item.versionId}") {
                            Column(
                                Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RecipeThumb(
                                    seed = item.variantId.toString(),
                                    imagePath = communityImage(item.imagePath ?: item.content.thumbPath),
                                    iconSize = 48.dp,
                                    cornerRadius = 24.dp,
                                    modifier = Modifier.fillMaxWidth().height(220.dp)
                                )
                                if (!item.familyTitle.equals(item.content.title, ignoreCase = true)) {
                                    Text(
                                        stringResource(R.string.community_version_of, item.familyTitle),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(item.content.title, style = MaterialTheme.typography.headlineMedium)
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

/** La question, puis « Non » et « Oui » de même taille et de même poids ; « Passer » dessous. */
@Composable
private fun AnswerBar(submitting: Boolean, onNo: () -> Unit, onYes: () -> Unit, onSkip: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, shadowElevation = 12.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = ScreenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.review_question), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AnswerButton(
                    text = stringResource(R.string.review_no),
                    icon = Icons.Rounded.ThumbDown,
                    container = colors.tertiaryContainer,
                    content = colors.onTertiaryContainer,
                    enabled = !submitting,
                    onClick = onNo,
                    modifier = Modifier.weight(1f)
                )
                AnswerButton(
                    text = stringResource(R.string.review_yes),
                    icon = Icons.Rounded.ThumbUp,
                    container = colors.primaryContainer,
                    content = colors.onPrimaryContainer,
                    enabled = !submitting,
                    onClick = onYes,
                    modifier = Modifier.weight(1f)
                )
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (submitting) {
                    AiSpinner(size = 28.dp, modifier = Modifier.padding(vertical = 10.dp))
                } else {
                    TextButton(onClick = onSkip) { Text(stringResource(R.string.skip)) }
                }
            }
        }
    }
}

@Composable
private fun AnswerButton(
    text: String,
    icon: ImageVector,
    container: Color,
    content: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = container,
        contentColor = content,
        interactionSource = interaction,
        modifier = modifier.height(56.dp).scaledBy(pressScale(interaction))
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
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
