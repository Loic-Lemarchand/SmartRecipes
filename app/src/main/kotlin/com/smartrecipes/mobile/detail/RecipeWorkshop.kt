package com.smartrecipes.mobile.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.cooking.AiAvatar
import com.smartrecipes.mobile.cooking.AnswerBubble
import com.smartrecipes.mobile.cooking.AssistantError
import com.smartrecipes.mobile.cooking.AssistantInput
import com.smartrecipes.mobile.cooking.QuestionBubble
import com.smartrecipes.mobile.safety.AiResultKind
import com.smartrecipes.mobile.safety.ReportAiButton
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.domain.ai.DiffField
import com.smartrecipes.shared.domain.ai.DiffLine
import com.smartrecipes.shared.domain.model.Recipe

object RecipeWorkshopTestTags {
    const val OPEN = "workshop_open"
    const val SHEET = "workshop_sheet"
    const val SAVE = "workshop_save"
}

private const val SHEET_HEIGHT = 0.92f

/** Changements montrés d'emblée sous une réponse ; les autres se déplient. */
private const val SHOWN_CHANGES = 6

/** Entrée de l'atelier sur la fiche ; [premium] : pas abonné, l'entrée mène à l'offre. */
@Composable
internal fun WorkshopEntry(
    premium: Boolean,
    changes: Int,
    hasConversation: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = colors.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 4.dp)
            .testTag(RecipeWorkshopTestTags.OPEN)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Tune,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                when {
                    changes > 0 -> pluralStringResource(R.plurals.workshop_changes, changes, changes)
                    hasConversation -> stringResource(R.string.workshop_entry_resume)
                    else -> stringResource(R.string.workshop_entry)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp).weight(1f)
            )
            if (premium) {
                Text(
                    stringResource(R.string.workshop_premium),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary
                )
            }
        }
    }
}

/** Gestes de l'atelier, exécutés par [RecipeWorkshopViewModel]. */
internal class WorkshopActions(
    val onClose: () -> Unit,
    val onRestart: () -> Unit,
    val onInput: (String) -> Unit,
    /** Envoie ce message, ou la saisie si null. */
    val onSend: (String?) -> Unit,
    val onRetry: () -> Unit,
    val onUndo: () -> Unit,
    /** Enregistre : titre de la copie, ou null dans la recette. */
    val onSave: (String?) -> Unit,
    val onRestore: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecipeWorkshopSheet(recipe: Recipe, viewModel: RecipeWorkshopViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = viewModel::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(RecipeWorkshopTestTags.SHEET)
    ) {
        WorkshopContent(
            recipe = recipe,
            state = state,
            actions = WorkshopActions(
                onClose = viewModel::close,
                onRestart = { viewModel.restart(recipe) },
                onInput = viewModel::onInput,
                onSend = { text -> if (text == null) viewModel.send(recipe) else viewModel.send(recipe, text) },
                onRetry = viewModel::retry,
                onUndo = viewModel::undo,
                onSave = { copyTitle -> viewModel.save(recipe, copyTitle) },
                onRestore = { viewModel.restore(recipe) }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(SHEET_HEIGHT)
                .navigationBarsPadding()
                .imePadding()
        )
    }
}

/** Conversation, changements proposés sous chaque réponse, puis barre d'enregistrement et saisie. */
@Composable
internal fun WorkshopContent(
    recipe: Recipe,
    state: WorkshopUi,
    actions: WorkshopActions,
    modifier: Modifier = Modifier
) {
    var askSave by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        WorkshopHeader(
            title = (state.draft ?: recipe).title,
            canRestart = state.messages.isNotEmpty() && !state.asking && !state.saving,
            actions = actions
        )
        val list = rememberLazyListState()
        LaunchedEffect(state.messages.size, state.asking) {
            // L'introduction est l'élément 0 : le dernier échange est donc à l'index `size`.
            if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.size)
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                WorkshopIntro(
                    showSuggestions = state.messages.isEmpty(),
                    enabled = !state.saving,
                    onSend = actions.onSend
                )
            }
            itemsIndexed(state.messages) { index, message ->
                WorkshopExchange(
                    message = message,
                    last = index == state.messages.lastIndex,
                    undoable = index == state.undoable,
                    actions = actions
                )
            }
        }
        state.notice?.let { WorkshopNotice(it.asString(), state, actions.onRestore) }
        if (state.changeCount > 0) {
            SaveBar(
                changes = state.changeCount,
                enabled = !state.asking && !state.saving,
                onSave = { askSave = true }
            )
        }
        AssistantInput(
            question = state.input,
            asking = state.asking || state.saving,
            onQuestion = actions.onInput,
            onSend = { actions.onSend(null) },
            placeholder = R.string.workshop_placeholder
        )
    }
    if (askSave) {
        val copyTitle = stringResource(R.string.assistant_copy_title, (state.draft ?: recipe).title)
        SaveDialog(
            onChoice = { inCopy ->
                askSave = false
                actions.onSave(if (inCopy) copyTitle else null)
            },
            onDismiss = { askSave = false }
        )
    }
}

@Composable
private fun WorkshopHeader(title: String, canRestart: Boolean, actions: WorkshopActions) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onClose) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.workshop_close))
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.workshop_title), style = MaterialTheme.typography.titleMedium)
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (canRestart) {
            TextButton(onClick = actions.onRestart) { Text(stringResource(R.string.workshop_restart)) }
        }
    }
}

@Composable
private fun WorkshopIntro(showSuggestions: Boolean, enabled: Boolean, onSend: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            AiAvatar()
            Text(
                stringResource(R.string.workshop_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
        if (showSuggestions) {
            Suggestions(RecipeWorkshopViewModel.SUGGESTIONS.map { stringResource(it) }, enabled, onSend)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(texts: List<String>, enabled: Boolean, onSend: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        texts.forEach { text ->
            SuggestionChip(
                onClick = { onSend(text) },
                enabled = enabled,
                label = { Text(text) },
                shape = CircleShape
            )
        }
    }
}

@Composable
private fun WorkshopExchange(message: WorkshopMessage, last: Boolean, undoable: Boolean, actions: WorkshopActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuestionBubble(message.text)
        Row(verticalAlignment = Alignment.Top) {
            AiAvatar()
            Column(
                Modifier.padding(start = 10.dp).weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val revision = message.revision
                when {
                    message.error != null -> AssistantError(message.error.asString(), actions.onRetry)
                    revision == null -> AiThinking(
                        listOf(
                            stringResource(R.string.workshop_thinking_1),
                            stringResource(R.string.workshop_thinking_2)
                        ),
                        size = 40.dp,
                        showElapsed = false
                    )
                    else -> {
                        AnswerBubble(revision.answer)
                        if (message.changes.isNotEmpty()) {
                            ChangesCard(message.changes, message.undone, undoable, actions.onUndo)
                        }
                        if (last) Suggestions(revision.suggestions, enabled = true, onSend = actions.onSend)
                        ReportAiButton(AiResultKind.ANSWER, excerpt = "${message.text} — ${revision.answer}")
                    }
                }
            }
        }
    }
}

/** Changements d'une proposition, avant / après, avec « Annuler » pour la dernière. */
@Composable
private fun ChangesCard(changes: List<DiffLine>, undone: Boolean, undoable: Boolean, onUndo: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (undone) {
                Text(
                    stringResource(R.string.workshop_undone),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                return@Column
            }
            val hidden = if (expanded) 0 else (changes.size - SHOWN_CHANGES).coerceAtLeast(0)
            changes.dropLast(hidden).forEach { ChangeLine(it) }
            if (hidden > 0) {
                TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(0.dp)) {
                    Text(pluralStringResource(R.plurals.workshop_more, hidden, hidden))
                }
            }
            if (undoable) {
                TextButton(onClick = onUndo, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.workshop_undo))
                }
            }
        }
    }
}

@Composable
private fun ChangeLine(line: DiffLine) {
    val colors = MaterialTheme.colorScheme
    val what = when (line.field) {
        DiffField.TITLE -> stringResource(R.string.workshop_diff_title)
        DiffField.SERVINGS -> stringResource(R.string.workshop_diff_servings)
        DiffField.PREP_TIME -> stringResource(R.string.workshop_diff_prep)
        DiffField.COOK_TIME -> stringResource(R.string.workshop_diff_cook)
        DiffField.INGREDIENT -> stringResource(R.string.workshop_diff_ingredient)
        DiffField.STEP -> stringResource(R.string.workshop_diff_step, line.number ?: 0)
    }
    val label = when {
        line.before == null -> stringResource(R.string.workshop_diff_added, what)
        line.after == null -> stringResource(R.string.workshop_diff_removed, what)
        else -> what
    }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.primary)
        line.before?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough
            )
        }
        line.after?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface) }
    }
}

@Composable
private fun WorkshopNotice(text: String, state: WorkshopUi, onRestore: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.noticeIsError) colors.error else colors.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (state.previous != null && !state.noticeIsError) {
            TextButton(onClick = onRestore, enabled = !state.saving) { Text(stringResource(R.string.planning_undo)) }
        }
    }
}

@Composable
private fun SaveBar(changes: Int, enabled: Boolean, onSave: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            pluralStringResource(R.plurals.workshop_changes, changes, changes),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Button(onClick = onSave, enabled = enabled, modifier = Modifier.testTag(RecipeWorkshopTestTags.SAVE)) {
            Text(stringResource(R.string.workshop_save))
        }
    }
}

@Composable
private fun SaveDialog(onChoice: (inCopy: Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workshop_save_title)) },
        text = { Text(stringResource(R.string.workshop_save_text)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onChoice(false) }) { Text(stringResource(R.string.assistant_substitute_here)) }
                TextButton(onClick = { onChoice(true) }) { Text(stringResource(R.string.assistant_substitute_copy)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}
