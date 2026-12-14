package com.smartrecipes.mobile.cooking

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.safety.AiResultKind
import com.smartrecipes.mobile.safety.ReportAiButton
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object CookingAssistantTestTags {
    const val OPEN = "assistant_open"
    const val INPUT = "assistant_input"
}

/** Assistant du mode cuisine : question en cours et dernière réponse. */
data class AssistantUi(
    val open: Boolean = false,
    val question: String = "",
    val asking: Boolean = false,
    val asked: String? = null,
    val answer: String? = null,
    val error: UiText? = null
)

/**
 * Assistant du mode cuisine (mode IA avancée) : une question libre sur la recette ou l'étape en
 * cours (« Je n'ai pas de beurre ? »), réponse courte et pratique de Gemini (`recipe-ai` « ask »).
 */
@HiltViewModel
class CookingAssistantViewModel @Inject constructor(
    aiMode: AiMode,
    private val recipeAi: RecipeAi
) : ViewModel() {

    val heavyAi: StateFlow<Boolean> = aiMode.heavyAiTask

    private val _state = MutableStateFlow(AssistantUi())
    val state: StateFlow<AssistantUi> = _state.asStateFlow()

    fun open() = _state.update { it.copy(open = true) }

    fun close() = _state.update { AssistantUi() }

    fun onQuestion(value: String) = _state.update { it.copy(question = value.take(MAX_QUESTION)) }

    fun ask(recipe: Recipe, stepIndex: Int, question: String = _state.value.question) {
        val text = question.trim()
        if (text.length < 2 || _state.value.asking) return
        _state.update { it.copy(asking = true, asked = text, question = "", answer = null, error = null) }
        viewModelScope.launch {
            try {
                val answer = recipeAi.ask(recipe, text, stepIndex)
                _state.update { it.copy(asking = false, answer = answer) }
            } catch (e: ImportException) {
                _state.update { it.copy(asking = false, error = AiMessages.of(e.importError)) }
            }
        }
    }

    companion object {
        const val MAX_QUESTION = 500

        /** Questions fréquentes proposées en un geste. */
        val SUGGESTIONS = listOf(
            R.string.assistant_suggest_substitute,
            R.string.assistant_suggest_done,
            R.string.assistant_suggest_ahead,
            R.string.assistant_suggest_keep
        )
    }
}

/** Bloc assistant du panneau de cuisine ; rien sans le mode IA avancée. */
@Composable
fun CookingAssistant(
    recipe: Recipe,
    stepIndex: Int,
    modifier: Modifier = Modifier,
    viewModel: CookingAssistantViewModel = hiltViewModel()
) {
    val heavyAi by viewModel.heavyAi.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!heavyAi) return
    val colors = MaterialTheme.colorScheme

    Column(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.open) {
            TextButton(onClick = viewModel::open, modifier = Modifier.testTag(CookingAssistantTestTags.OPEN)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.assistant_prompt), modifier = Modifier.padding(start = 6.dp))
            }
            return@Column
        }
        AnimatedVisibility(visible = state.asked != null) {
            Surface(shape = RoundedCornerShape(16.dp), color = colors.secondaryContainer) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.asked?.let {
                        Text(it, style = MaterialTheme.typography.labelLarge, color = colors.onSecondaryContainer)
                    }
                    when {
                        state.asking -> AiThinking(
                            listOf(
                                stringResource(R.string.assistant_thinking_1),
                                stringResource(R.string.assistant_thinking_2)
                            ),
                            size = 40.dp,
                            showElapsed = false
                        )
                        state.answer != null -> Column {
                            Text(
                                stringResource(R.string.ai_answer_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer
                            )
                            Text(
                                state.answer.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSecondaryContainer
                            )
                            ReportAiButton(
                                AiResultKind.ANSWER,
                                excerpt = listOfNotNull(state.asked, state.answer).joinToString(" — ")
                            )
                        }
                        state.error != null -> Text(
                            state.error?.asString().orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error
                        )
                    }
                }
            }
        }
        if (state.asked == null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CookingAssistantViewModel.SUGGESTIONS.forEach { id ->
                    val suggestion = stringResource(id)
                    AssistChip(onClick = { viewModel.onQuestion(suggestion) }, label = { Text(suggestion) })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.question,
                onValueChange = viewModel::onQuestion,
                placeholder = { Text(stringResource(R.string.assistant_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { viewModel.ask(recipe, stepIndex) }),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f).testTag(CookingAssistantTestTags.INPUT)
            )
            IconButton(onClick = { viewModel.ask(recipe, stepIndex) }, enabled = !state.asking) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(R.string.assistant_send))
            }
            IconButton(onClick = viewModel::close) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.assistant_close))
            }
        }
    }
}
