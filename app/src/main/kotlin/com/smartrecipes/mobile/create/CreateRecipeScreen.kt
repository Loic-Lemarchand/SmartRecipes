package com.smartrecipes.mobile.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

object CreateTestTags {
    const val TITLE = "create_title"
    const val SAVE = "create_save"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateRecipeScreen(
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ManualCreateViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Nouvelle recette") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Retour") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onEvent(CreateEvent.TitleChanged(it)) },
                label = { Text("Titre") },
                singleLine = true,
                isError = state.title.isBlank(),
                modifier = Modifier.fillMaxWidth().testTag(CreateTestTags.TITLE)
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = { viewModel.onEvent(CreateEvent.DescriptionChanged(it)) },
                label = { Text("Description") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.servings,
                onValueChange = { viewModel.onEvent(CreateEvent.ServingsChanged(it)) },
                label = { Text("Portions") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.ingredientsText,
                onValueChange = { viewModel.onEvent(CreateEvent.IngredientsChanged(it)) },
                label = { Text("Ingrédients (un par ligne)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.stepsText,
                onValueChange = { viewModel.onEvent(CreateEvent.StepsChanged(it)) },
                label = { Text("Étapes (une par ligne)") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { viewModel.onEvent(CreateEvent.Save) },
                enabled = state.canSave,
                modifier = Modifier.fillMaxWidth().testTag(CreateTestTags.SAVE)
            ) { Text("Enregistrer") }
        }
    }
}
