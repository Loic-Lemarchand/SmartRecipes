package com.smartrecipes.mobile.create

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding

object CreateTestTags {
    const val TITLE = "create_title"
    const val PEOPLE = "create_people"
    const val SAVE = "create_save"
    const val INGREDIENTS = "create_ingredients"
    const val STEPS = "create_steps"
    const val NOTES = "create_notes"
}

/**
 * Création manuelle (`origin = CREATED`) ou modification d'une recette (design §10.5, EX-43).
 * Ingrédients et étapes sont des listes de lignes : saisie une par une ou collage de plusieurs.
 */
@Composable
fun RecipeEditorScreen(
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RecipeEditorViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var titleTouched by rememberSaveable { mutableStateOf(false) }
    // Quitter avec une saisie non enregistrée (retour du téléphone ou flèche) : confirmation.
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val leave = { if (state.hasChanges) confirmLeave = true else onBack() }
    BackHandler(enabled = state.hasChanges) { confirmLeave = true }

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = {
                Text(
                    stringResource(
                        if (state.isEdit) R.string.editor_discard_changes else R.string.editor_discard_recipe
                    )
                )
            },
            text = { Text(stringResource(R.string.editor_discard_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    onBack()
                }) { Text(stringResource(R.string.abandon), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.editor_keep_editing)) }
            }
        )
    }

    val shape = RoundedCornerShape(18.dp)
    val colors = OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    )

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            ScreenHeader(
                title = stringResource(if (state.isEdit) R.string.detail_edit else R.string.job_new_recipe),
                onBack = leave,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        },
        bottomBar = {
            PrimaryButton(
                stringResource(R.string.save),
                onClick = viewModel::save,
                enabled = state.canSave,
                loading = state.saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = ScreenPadding, vertical = 14.dp)
                    .testTag(CreateTestTags.SAVE)
            )
        }
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = state.title,
                onValueChange = {
                    titleTouched = true
                    viewModel.onTitleChanged(it)
                },
                label = { Text(stringResource(R.string.title)) },
                singleLine = true,
                isError = titleTouched && state.title.isBlank(),
                supportingText = if (titleTouched && state.title.isBlank()) {
                    { Text(stringResource(R.string.title_required)) }
                } else {
                    null
                },
                shape = shape,
                colors = colors,
                textStyle = MaterialTheme.typography.titleMedium,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().testTag(CreateTestTags.TITLE)
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::onDescriptionChanged,
                label = { Text(stringResource(R.string.description)) },
                minLines = 2,
                shape = shape,
                colors = colors,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.people,
                onValueChange = viewModel::onPeopleChanged,
                label = { Text(stringResource(R.string.servings)) },
                singleLine = true,
                shape = shape,
                colors = colors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(160.dp).testTag(CreateTestTags.PEOPLE)
            )

            TagEditor(
                tags = state.tags,
                input = state.tagInput,
                suggestions = state.tagSuggestions,
                onInput = viewModel::onTagInput,
                onSubmit = viewModel::submitTag,
                onAdd = viewModel::addTag,
                onRemove = viewModel::removeTag,
                modifier = Modifier.padding(top = 4.dp)
            )

            EditableLineList(
                title = stringResource(R.string.detail_tab_ingredients),
                hint = stringResource(R.string.editor_ingredients_hint),
                placeholder = stringResource(R.string.editor_ingredients_placeholder),
                lines = state.ingredients,
                input = state.ingredientInput,
                onInputChange = { viewModel.onInputChanged(EditorList.INGREDIENTS, it) },
                onChange = { i, text -> viewModel.updateLine(EditorList.INGREDIENTS, i, text) },
                onRemove = { viewModel.removeLine(EditorList.INGREDIENTS, it) },
                onMove = { from, to -> viewModel.moveLine(EditorList.INGREDIENTS, from, to) },
                testTagPrefix = CreateTestTags.INGREDIENTS,
                modifier = Modifier.padding(top = 8.dp)
            )

            EditableLineList(
                title = stringResource(R.string.steps),
                hint = stringResource(R.string.editor_steps_hint),
                placeholder = stringResource(R.string.editor_steps_placeholder),
                lines = state.steps,
                input = state.stepInput,
                onInputChange = { viewModel.onInputChanged(EditorList.STEPS, it) },
                onChange = { i, text -> viewModel.updateLine(EditorList.STEPS, i, text) },
                onRemove = { viewModel.removeLine(EditorList.STEPS, it) },
                onMove = { from, to -> viewModel.moveLine(EditorList.STEPS, from, to) },
                numbered = true,
                testTagPrefix = CreateTestTags.STEPS,
                modifier = Modifier.padding(top = 8.dp)
            )

            OutlinedTextField(
                value = state.notes,
                onValueChange = viewModel::onNotesChanged,
                label = { Text(stringResource(R.string.recipe_notes)) },
                supportingText = { Text(stringResource(R.string.recipe_notes_hint)) },
                minLines = 3,
                shape = shape,
                colors = colors,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 16.dp)
                    .testTag(CreateTestTags.NOTES)
            )
        }
    }
}
