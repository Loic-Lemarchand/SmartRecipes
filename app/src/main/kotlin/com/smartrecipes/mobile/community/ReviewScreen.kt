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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton

/** Raisons d'un refus (community.md §3.2). */
private val REJECT_REASONS = listOf(
    "QUANTITIES" to "Quantités",
    "MISSING_STEP" to "Étape manquante",
    "DUPLICATE" to "Doublon",
    "NOT_A_RECIPE" to "Pas une recette",
    "INAPPROPRIATE" to "Inapproprié"
)

/** « À vérifier » : une recette à la fois, l'auteur n'est pas montré. */
@Composable
fun ReviewScreen(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: ReviewViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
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
                            "Cette recette est-elle cohérente (quantités, étapes, sécurité) ?",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Non", onClick = { rejecting = true }, enabled = !state.submitting)
                            PrimaryButton(
                                "Oui, cohérente",
                                onClick = { viewModel.answer(approve = true) },
                                loading = state.submitting,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TextButton(onClick = viewModel::skip, enabled = !state.submitting) { Text("Passer") }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
            val progress = if (state.reviewed > 0) {
                "${state.reviewed} relue(s) · merci !"
            } else {
                "Aidez à vérifier 3 recettes"
            }
            ScreenHeader(title = "À vérifier", subtitle = progress, onBack = onBack)
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading && item == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.error != null && item == null -> ErrorState(state.error!!, onRetry = viewModel::load)
                    item == null -> EmptyState(
                        icon = Icons.AutoMirrored.Rounded.FactCheck,
                        title = "Rien à vérifier",
                        message = "Aucune recette n’attend votre avis pour l’instant. Merci de votre aide !",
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
                                    "Plat « ${item.familyTitle} » · version ${item.versionNumber}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(item.content.title, style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    "${item.approveCount} avis favorable(s) · ${item.rejectCount} défavorable(s)",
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
        title = { Text("Qu’est-ce qui ne va pas ?") },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                REJECT_REASONS.forEach { (code, label) ->
                    FilterChip(
                        selected = code in selected,
                        onClick = { selected = if (code in selected) selected - code else selected + code },
                        label = { Text(label) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }, enabled = selected.isNotEmpty()) { Text("Envoyer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}
