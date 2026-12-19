package com.smartrecipes.mobile.cooking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.shared.domain.ai.AssistantExchange
import com.smartrecipes.shared.domain.ai.AssistantReply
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

/**
 * Un échange de la conversation : question, étape affichée à ce moment-là, puis réponse (ou
 * erreur). [reply] et [error] nuls = réponse attendue. [started] : gestes déjà faits (indices).
 */
data class AssistantMessage(
    val question: String,
    val stepIndex: Int,
    val reply: AssistantReply? = null,
    val error: UiText? = null,
    val started: Set<Int> = emptySet()
) {
    val pending: Boolean get() = reply == null && error == null
}

/** Question toute faite ; [askNow] faux = placée dans la saisie, à compléter. */
data class Suggestion(val text: Int, val askNow: Boolean)

/** Assistant du mode cuisine : conversation de la recette en cours et question en saisie. */
data class AssistantUi(
    val open: Boolean = false,
    val recipeId: String? = null,
    val question: String = "",
    val messages: List<AssistantMessage> = emptyList()
) {
    val asking: Boolean get() = messages.lastOrNull()?.pending == true
}

/**
 * Assistant du mode cuisine (mode IA avancée) : conversation libre sur la recette ou l'étape en
 * cours (« Je n'ai pas de beurre ? », « et sans four ? »), réponses courtes de `recipe-ai`
 * « ask » avec des gestes proposés (lancer un minuteur). La conversation reste le temps de la
 * recette : fermer l'assistant la garde, changer de recette la vide.
 */
@HiltViewModel
class CookingAssistantViewModel @Inject constructor(
    aiMode: AiMode,
    private val recipeAi: RecipeAi
) : ViewModel() {

    val heavyAi: StateFlow<Boolean> = aiMode.heavyAiTask

    private val _state = MutableStateFlow(AssistantUi())
    val state: StateFlow<AssistantUi> = _state.asStateFlow()

    /** Ouvre la conversation de [recipeId] ; celle d'une autre recette est vidée. */
    fun open(recipeId: String) = _state.update {
        if (it.recipeId == recipeId) it.copy(open = true) else AssistantUi(open = true, recipeId = recipeId)
    }

    fun close() = _state.update { it.copy(open = false) }

    /** Nouvelle conversation : questions et réponses effacées, l'assistant reste ouvert. */
    fun clear() = _state.update { if (it.asking) it else it.copy(messages = emptyList(), question = "") }

    fun onQuestion(value: String) = _state.update { it.copy(question = value.take(MAX_QUESTION)) }

    fun ask(recipe: Recipe, stepIndex: Int, question: String = _state.value.question) {
        val text = question.trim()
        if (text.length < 2 || _state.value.asking) return
        val history = _state.value.messages.mapNotNull { m ->
            m.reply?.let { AssistantExchange(m.question, it.answer) }
        }
        _state.update {
            it.copy(question = "", messages = (it.messages + AssistantMessage(text, stepIndex)).takeLast(MAX_MESSAGES))
        }
        send(recipe, text, stepIndex, history)
    }

    /** Repose la dernière question, restée sans réponse (erreur réseau, quota…). */
    fun retry(recipe: Recipe) {
        val last = _state.value.messages.lastOrNull() ?: return
        if (last.error == null) return
        val history = _state.value.messages.dropLast(1)
            .mapNotNull { m -> m.reply?.let { AssistantExchange(m.question, it.answer) } }
        replaceLast { it.copy(error = null) }
        send(recipe, last.question, last.stepIndex, history)
    }

    /** Note qu'un geste de la réponse [messageIndex] a été fait (bouton grisé ensuite). */
    fun markStarted(messageIndex: Int, actionIndex: Int) = _state.update { ui ->
        ui.copy(
            messages = ui.messages.mapIndexed { i, m ->
                if (i == messageIndex) m.copy(started = m.started + actionIndex) else m
            }
        )
    }

    private fun send(recipe: Recipe, question: String, stepIndex: Int, history: List<AssistantExchange>) {
        viewModelScope.launch {
            try {
                val reply = recipeAi.ask(recipe, question, stepIndex, history)
                replaceLast { it.copy(reply = reply) }
            } catch (e: ImportException) {
                replaceLast { it.copy(error = AiMessages.of(e.importError)) }
            }
        }
    }

    private fun replaceLast(transform: (AssistantMessage) -> AssistantMessage) = _state.update { ui ->
        if (ui.messages.isEmpty()) ui else ui.copy(messages = ui.messages.dropLast(1) + transform(ui.messages.last()))
    }

    companion object {
        const val MAX_QUESTION = 500
        private const val MAX_MESSAGES = 20

        /**
         * Questions fréquentes proposées en un geste : posées tout de suite, sauf le remplacement,
         * mis dans la saisie pour y nommer l'ingrédient.
         */
        val SUGGESTIONS = listOf(
            Suggestion(R.string.assistant_suggest_done, askNow = true),
            Suggestion(R.string.assistant_suggest_substitute, askNow = false),
            Suggestion(R.string.assistant_suggest_ahead, askNow = true),
            Suggestion(R.string.assistant_suggest_keep, askNow = true)
        )
    }
}
