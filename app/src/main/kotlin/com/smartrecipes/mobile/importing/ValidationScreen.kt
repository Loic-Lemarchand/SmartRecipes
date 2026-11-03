package com.smartrecipes.mobile.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

object ValidationTestTags {
    const val TITLE = "validation_title"
    const val DESCRIPTION = "validation_description"
    const val SAVE = "validation_save"
    const val CONFIDENCE_BANNER = "validation_confidence_banner"
    const val ABANDON_DIALOG = "validation_abandon_dialog"
}

/** Écran de validation d'un import (design §10.3). Formulaire pré-rempli éditable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValidationScreen(
    onSaved: () -> Unit,
    onAbandon: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ValidationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAbandonDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Valider la recette") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.showLowConfidenceBanner) {
                Card(modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.CONFIDENCE_BANNER)) {
                    Text(
                        "Vérifiez attentivement : l'extraction est peu fiable.",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onEvent(ValidationEvent.TitleChanged(it)) },
                label = { Text("Titre") },
                singleLine = true,
                isError = state.title.isBlank(),
                modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.TITLE),
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = { viewModel.onEvent(ValidationEvent.DescriptionChanged(it)) },
                label = { Text("Description") },
                modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.DESCRIPTION),
            )

            Text("${state.ingredients.size} ingrédient(s), ${state.steps.size} étape(s)")

            Button(
                onClick = { viewModel.onEvent(ValidationEvent.Save) },
                enabled = state.canSave,
                modifier = Modifier.fillMaxWidth().testTag(ValidationTestTags.SAVE),
            ) { Text("Enregistrer") }

            TextButton(onClick = { if (state.isDirty) showAbandonDialog = true else onAbandon() }) {
                Text("Abandonner")
            }
        }
    }

    if (showAbandonDialog) {
        AlertDialog(
            modifier = Modifier.testTag(ValidationTestTags.ABANDON_DIALOG),
            onDismissRequest = { showAbandonDialog = false },
            title = { Text("Abandonner l'import ?") },
            text = { Text("Les modifications seront perdues.") },
            confirmButton = { TextButton(onClick = onAbandon) { Text("Abandonner") } },
            dismissButton = { TextButton(onClick = { showAbandonDialog = false }) { Text("Continuer") } },
        )
    }
}
