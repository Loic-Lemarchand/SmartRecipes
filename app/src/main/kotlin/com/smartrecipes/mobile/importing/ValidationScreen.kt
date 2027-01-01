package com.smartrecipes.mobile.importing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter

object ValidationTestTags {
    const val TITLE = "validation_title"
    const val DESCRIPTION = "validation_description"
    const val NOTES = "validation_notes"
    const val SAVE = "validation_save"
    const val CONFIDENCE_BANNER = "validation_confidence_banner"
    const val ABANDON_DIALOG = "validation_abandon_dialog"
}

/** Écran de validation d'un import (design §10.3). Formulaire pré-rempli éditable. */
@Composable
fun ValidationScreen(
    onSaved: () -> Unit,
    onAbandon: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ValidationViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAbandonDialog by remember { mutableStateOf(false) }
    var titleTouched by rememberSaveable { mutableStateOf(false) }
    val requestAbandon = { if (state.isDirty) showAbandonDialog = true else onAbandon() }

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.validation_title),
                subtitle = stringResource(R.string.public_imported),
                onBack = requestAbandon,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = ScreenPadding, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SecondaryButton(stringResource(R.string.abandon), onClick = requestAbandon)
                        PrimaryButton(
                            stringResource(R.string.validation_save),
                            onClick = { viewModel.onEvent(ValidationEvent.Save) },
                            enabled = state.canSave,
                            loading = state.saving,
                            modifier = Modifier
                                .weight(1f)
                                .testTag(ValidationTestTags.SAVE)
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.showLowConfidenceBanner) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(14.dp)
                        .testTag(ValidationTestTags.CONFIDENCE_BANNER),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        if (state.analyzedLocally) {
                            stringResource(R.string.validation_fallback)
                        } else {
                            stringResource(R.string.validation_low_confidence)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            val fieldColors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            )
            OutlinedTextField(
                value = state.title,
                onValueChange = {
                    titleTouched = true
                    viewModel.onEvent(ValidationEvent.TitleChanged(it))
                },
                label = { Text(stringResource(R.string.title)) },
                singleLine = true,
                isError = titleTouched && state.title.isBlank(),
                supportingText = if (titleTouched && state.title.isBlank()) {
                    { Text(stringResource(R.string.title_required)) }
                } else {
                    null
                },
                shape = RoundedCornerShape(18.dp),
                colors = fieldColors,
                textStyle = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.TITLE)
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = { viewModel.onEvent(ValidationEvent.DescriptionChanged(it)) },
                label = { Text(stringResource(R.string.description)) },
                shape = RoundedCornerShape(18.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.DESCRIPTION)
            )

            SectionLabel(stringResource(R.string.ingredients_count, state.ingredients.size))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.ingredients.forEach { IngredientLine(it) }
            }

            SectionLabel(stringResource(R.string.detail_tab_steps, state.steps.size))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.steps.forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "${i + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.widthIn(min = 20.dp)
                        )
                        Text(step.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
            }
            OutlinedTextField(
                value = state.notes,
                onValueChange = { viewModel.onEvent(ValidationEvent.NotesChanged(it)) },
                label = { Text(stringResource(R.string.recipe_notes)) },
                supportingText = { Text(stringResource(R.string.recipe_notes_hint)) },
                shape = RoundedCornerShape(18.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.NOTES)
            )
        }
    }

    if (showAbandonDialog) {
        AlertDialog(
            modifier = Modifier.testTag(ValidationTestTags.ABANDON_DIALOG),
            onDismissRequest = { showAbandonDialog = false },
            title = { Text(stringResource(R.string.validation_abandon_title)) },
            text = { Text(stringResource(R.string.changes_lost)) },
            confirmButton = { TextButton(onClick = onAbandon) { Text(stringResource(R.string.abandon)) } },
            dismissButton = {
                TextButton(onClick = { showAbandonDialog = false }) { Text(stringResource(R.string.continue_action)) }
            }
        )
    }
}

/** Ligne d'ingrédient : pastille de quantité (lue par l'IA) puis nom. */
@Composable
private fun IngredientLine(ingredient: Ingredient) {
    val quantity = QuantityFormatter.format(ingredient.quantity, ingredient.unit, UnitSystem.METRIC)
    val missing = quantity.isEmpty()
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .widthIn(min = 72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (missing) colors.surfaceContainer else colors.primaryContainer)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (missing) "—" else quantity,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (missing) colors.onSurfaceVariant else colors.onPrimaryContainer,
                    textAlign = TextAlign.Center
                )
            }
            Text(
                listOfNotNull(ingredient.name, ingredient.note).joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
