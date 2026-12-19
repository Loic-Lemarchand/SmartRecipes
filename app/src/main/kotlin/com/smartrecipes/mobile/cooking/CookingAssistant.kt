package com.smartrecipes.mobile.cooking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.safety.AiResultKind
import com.smartrecipes.mobile.safety.ReportAiButton
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.domain.ai.AssistantAction
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.kitchen.TimerMath

object CookingAssistantTestTags {
    const val OPEN = "assistant_open"
    const val INPUT = "assistant_input"
    const val CHAT = "assistant_chat"
    const val TIMER_ACTION = "assistant_timer_action"
}

/**
 * Entrée de l'assistant sous l'étape, en forme de champ de saisie : un toucher ouvre la
 * conversation à la place de l'étape. « Reprendre » si des échanges existent déjà.
 */
@Composable
fun AssistantEntry(hasConversation: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = colors.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 4.dp)
            .testTag(CookingAssistantTestTags.OPEN)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                stringResource(if (hasConversation) R.string.assistant_resume else R.string.assistant_prompt),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

/**
 * Conversation de l'assistant, à la place de l'étape dans le panneau de cuisine : bulles
 * question / réponse, gestes sous chaque réponse (lancer un minuteur), saisie en bas.
 * [onStartTimer] reçoit l'étape de la question et la durée ; le panneau revient alors à l'étape.
 */
@Composable
fun AssistantChat(
    recipe: Recipe,
    stepIndex: Int,
    viewModel: CookingAssistantViewModel,
    state: AssistantUi,
    onStartTimer: (step: Int, seconds: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().testTag(CookingAssistantTestTags.CHAT)) {
        AssistantHeader(
            recipe = recipe,
            stepIndex = stepIndex,
            canClear = state.messages.isNotEmpty() && !state.asking,
            onBack = viewModel::close,
            onClear = viewModel::clear
        )
        val list = rememberLazyListState()
        LaunchedEffect(state.messages.size, state.asking) {
            if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.size)
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AssistantIntro(
                    showSuggestions = state.messages.isEmpty(),
                    onSuggestion = { suggestion, text ->
                        if (suggestion.askNow) viewModel.ask(recipe, stepIndex, text) else viewModel.onQuestion(text)
                    }
                )
            }
            itemsIndexed(state.messages) { index, message ->
                AssistantExchangeItem(
                    message = message,
                    onRetry = { viewModel.retry(recipe) },
                    onAction = { actionIndex, action ->
                        when (action) {
                            is AssistantAction.Timer -> {
                                viewModel.markStarted(index, actionIndex)
                                onStartTimer(message.stepIndex, action.seconds)
                            }
                        }
                    }
                )
            }
        }
        AssistantInput(
            question = state.question,
            asking = state.asking,
            onQuestion = viewModel::onQuestion,
            onSend = { viewModel.ask(recipe, stepIndex) }
        )
    }
}

@Composable
private fun AssistantHeader(
    recipe: Recipe,
    stepIndex: Int,
    canClear: Boolean,
    onBack: () -> Unit,
    onClear: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.assistant_back))
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.assistant_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    R.string.assistant_about_step,
                    stepIndex + 1,
                    recipe.steps.getOrNull(stepIndex)?.text.orEmpty()
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (canClear) {
            TextButton(onClick = onClear) { Text(stringResource(R.string.assistant_new)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantIntro(showSuggestions: Boolean, onSuggestion: (Suggestion, String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            AiAvatar()
            Text(
                stringResource(R.string.assistant_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
        if (showSuggestions) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CookingAssistantViewModel.SUGGESTIONS.forEach { suggestion ->
                    val text = stringResource(suggestion.text)
                    SuggestionChip(
                        onClick = { onSuggestion(suggestion, text) },
                        label = { Text(text) },
                        shape = CircleShape
                    )
                }
            }
        }
    }
}

@Composable
private fun AiAvatar() {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(28.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.onPrimaryContainer,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Une question (bulle à droite) et sa réponse (à gauche), ou l'attente, ou l'erreur. */
@Composable
private fun AssistantExchangeItem(
    message: AssistantMessage,
    onRetry: () -> Unit,
    onAction: (Int, AssistantAction) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                color = colors.primary,
                modifier = Modifier.widthIn(max = 300.dp)
            ) {
                Text(
                    message.question,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        Row(verticalAlignment = Alignment.Top) {
            AiAvatar()
            Column(Modifier.padding(start = 10.dp).weight(1f, fill = false)) {
                when {
                    message.pending -> AiThinking(
                        listOf(
                            stringResource(R.string.assistant_thinking_1),
                            stringResource(R.string.assistant_thinking_2)
                        ),
                        size = 40.dp,
                        showElapsed = false
                    )
                    message.error != null -> AssistantError(message.error.asString(), onRetry)
                    else -> AssistantAnswer(message, onAction)
                }
            }
        }
    }
}

@Composable
private fun AssistantError(text: String, onRetry: () -> Unit) {
    Column {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.retry), modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun AssistantAnswer(message: AssistantMessage, onAction: (Int, AssistantAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val reply = message.reply ?: return
    Surface(
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
        color = colors.surfaceContainerHigh
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(reply.answer, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            Text(
                stringResource(R.string.ai_answer_label),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
    reply.actions.forEachIndexed { index, action ->
        when (action) {
            is AssistantAction.Timer -> TimerAction(
                action = action,
                started = index in message.started,
                onClick = { onAction(index, action) }
            )
        }
    }
    ReportAiButton(AiResultKind.ANSWER, excerpt = "${message.question} — ${reply.answer}")
}

/** Bouton « Cuisson des pâtes · 10:00 » ; une fois lancé, grisé « Minuteur lancé · 10:00 ». */
@Composable
private fun TimerAction(action: AssistantAction.Timer, started: Boolean, onClick: () -> Unit) {
    val clock = TimerMath.formatClock(action.seconds)
    FilledTonalButton(
        onClick = onClick,
        enabled = !started,
        shape = CircleShape,
        modifier = Modifier.padding(top = 8.dp).testTag(CookingAssistantTestTags.TIMER_ACTION)
    ) {
        Icon(
            if (started) Icons.Rounded.Check else Icons.Outlined.Timer,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Text(
            if (started) {
                stringResource(R.string.assistant_timer_started, clock)
            } else {
                stringResource(
                    R.string.assistant_timer_action,
                    action.label.ifBlank { stringResource(R.string.timer) },
                    clock
                )
            },
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@Composable
private fun AssistantInput(question: String, asking: Boolean, onQuestion: (String) -> Unit, onSend: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = question,
            onValueChange = onQuestion,
            placeholder = { Text(stringResource(R.string.assistant_placeholder)) },
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.weight(1f).testTag(CookingAssistantTestTags.INPUT)
        )
        FilledIconButton(
            onClick = onSend,
            enabled = !asking && question.trim().length >= 2,
            modifier = Modifier.padding(start = 8.dp).size(48.dp)
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(R.string.assistant_send))
        }
    }
}
