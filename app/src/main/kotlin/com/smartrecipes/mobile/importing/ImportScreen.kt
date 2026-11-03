package com.smartrecipes.mobile.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

object ImportTestTags {
    const val TEXT = "import_text"
    const val SUBMIT = "import_submit"
    const val ERROR = "import_error"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    onParsed: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.readyToValidate) {
        if (state.readyToValidate) {
            viewModel.consumeNavigation()
            onParsed()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Importer un texte") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Collez le texte d'une recette (au moins ${ImportUiState.MIN_TEXT} caractères).",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = state.text,
                onValueChange = viewModel::onTextChanged,
                label = { Text("Texte de la recette") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ImportTestTags.TEXT),
                minLines = 6,
            )
            state.errorMessage?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(ImportTestTags.ERROR),
                )
            }
            Button(
                onClick = viewModel::importText,
                enabled = state.canImport,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ImportTestTags.SUBMIT),
            ) { Text(if (state.importing) "Analyse en cours…" else "Analyser") }
        }
    }
}
