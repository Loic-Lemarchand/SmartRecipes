package com.smartrecipes.mobile.cooking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.ai.AssistantAction
import com.smartrecipes.shared.domain.ai.AssistantExchange
import com.smartrecipes.shared.domain.ai.AssistantReply
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.RecipeSubstitution
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe
import com.smartrecipes.shared.domain.usecase.recipe.EditRecipe
import com.smartrecipes.shared.domain.usecase.shopping.AddManualShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Un échange de la conversation : question, étape affichée à ce moment-là (nulle : question posée
 * depuis la fiche, hors cuisine), puis réponse (ou erreur). [reply] et [error] nuls = réponse
 * attendue. [done] : gestes faits (index → texte affiché à la place du bouton) ; [busy] : geste en
 * cours ; [actionError] : dernier geste raté.
 */
data class AssistantMessage(
    val question: String,
    val stepIndex: Int?,
    val reply: AssistantReply? = null,
    val error: UiText? = null,
    val done: Map<Int, UiText> = emptyMap(),
    val busy: Int? = null,
    val actionError: UiText? = null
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
 * Assistant de la recette (mode IA avancée) : conversation libre sur la recette ou l'étape en
 * cours (« Je n'ai pas de beurre ? », « et sans four ? »), réponses courtes de `recipe-ai`
 * « ask » avec des gestes proposés (lancer un minuteur). Ouvert depuis la fiche (sans commencer
 * la recette) ou depuis le panneau de cuisine : même modèle pour l'écran, donc la conversation
 * commencée sur la fiche continue en cuisine. Fermer l'assistant la garde, changer de recette la vide.
 */
@HiltViewModel
class CookingAssistantViewModel @Inject constructor(
    aiMode: AiMode,
    private val recipeAi: RecipeAi,
    private val ensureShoppingList: EnsureShoppingList,
    private val addManualItem: AddManualShoppingItem,
    private val editRecipe: EditRecipe,
    private val createRecipe: CreateManualRecipe,
    private val currentUser: CurrentUserProvider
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

    fun ask(recipe: Recipe, stepIndex: Int?, question: String = _state.value.question) {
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

    /** Note qu'un geste de la réponse [messageIndex] a été fait : [label] remplace le bouton. */
    fun markDone(messageIndex: Int, actionIndex: Int, label: UiText) = updateMessage(messageIndex) {
        it.copy(done = it.done + (actionIndex to label), busy = null, actionError = null)
    }

    /** Ajoute l'article proposé à la liste de courses (celle de la famille s'il y en a une). */
    fun addToShopping(messageIndex: Int, actionIndex: Int, action: AssistantAction.Shopping) =
        runAction(messageIndex, actionIndex) {
            val list = ensureShoppingList() ?: error("liste de courses introuvable")
            addManualItem(list, action.item.take(AddManualShoppingItem.MAX_NAME))
                ?: error("article illisible")
            UiText.Res(R.string.assistant_action_shopping_done, listOf(action.item))
        }

    /**
     * Remplace l'ingrédient dans [recipe] ([inCopy] faux) ou dans une copie titrée [copyTitle].
     * La recette modifiée revient au panneau par la base (même écran).
     */
    fun substitute(
        messageIndex: Int,
        actionIndex: Int,
        recipe: Recipe,
        action: AssistantAction.Substitute,
        inCopy: Boolean,
        copyTitle: String
    ) = runAction(messageIndex, actionIndex) {
        if (inCopy) {
            val owner = currentUser.currentUserId() ?: error("pas de compte")
            val copy = RecipeSubstitution.copy(
                recipe,
                action.ingredientIndex,
                action.replacement,
                copyTitle,
                action.steps
            )
                ?: error("ingrédient introuvable")
            // Copie à soi, même d'une recette partagée par la famille.
            createRecipe(copy.copy(ownerId = owner))
            UiText.Res(R.string.assistant_action_copied, listOf(copyTitle))
        } else {
            val changed = RecipeSubstitution.apply(recipe, action.ingredientIndex, action.replacement, action.steps)
                ?: error("ingrédient introuvable")
            editRecipe(changed, recipe.origin)
            UiText.Res(R.string.assistant_action_substituted)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun runAction(messageIndex: Int, actionIndex: Int, block: suspend () -> UiText) {
        val message = _state.value.messages.getOrNull(messageIndex) ?: return
        if (message.busy != null || actionIndex in message.done) return
        updateMessage(messageIndex) { it.copy(busy = actionIndex, actionError = null) }
        viewModelScope.launch {
            try {
                markDone(messageIndex, actionIndex, block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.warn("assistant_action_failed type=${e::class.simpleName}")
                updateMessage(messageIndex) {
                    it.copy(busy = null, actionError = UiText.Res(R.string.assistant_action_failed))
                }
            }
        }
    }

    private fun updateMessage(index: Int, transform: (AssistantMessage) -> AssistantMessage) = _state.update { ui ->
        ui.copy(messages = ui.messages.mapIndexed { i, m -> if (i == index) transform(m) else m })
    }

    private fun send(recipe: Recipe, question: String, stepIndex: Int?, history: List<AssistantExchange>) {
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
