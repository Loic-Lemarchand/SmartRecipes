package com.smartrecipes.mobile.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.ai.AssistantExchange
import com.smartrecipes.shared.domain.ai.DiffLine
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.RecipeRevision
import com.smartrecipes.shared.domain.ai.RecipeRevisions
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe
import com.smartrecipes.shared.domain.usecase.recipe.EditRecipe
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
 * Un échange de l'atelier. [changes] : ce que la proposition change dans le brouillon (vide : simple
 * avis) ; [undone] : proposition annulée. [revision] et [error] nuls = réponse attendue.
 */
data class WorkshopMessage(
    val text: String,
    val revision: RecipeRevision? = null,
    val changes: List<DiffLine> = emptyList(),
    val undone: Boolean = false,
    val error: UiText? = null
) {
    val pending: Boolean get() = revision == null && error == null
}

/**
 * Atelier d'une recette. [base] : la recette telle qu'elle est enregistrée ; [versions] : brouillons
 * successifs, un par proposition gardée. [notice] : dernier résultat ; [previous] : recette
 * remplacée, que l'on peut rétablir.
 */
data class WorkshopUi(
    val open: Boolean = false,
    val base: Recipe? = null,
    val versions: List<Recipe> = emptyList(),
    val input: String = "",
    val messages: List<WorkshopMessage> = emptyList(),
    val saving: Boolean = false,
    val notice: UiText? = null,
    val noticeIsError: Boolean = false,
    val previous: Recipe? = null
) {
    val asking: Boolean get() = messages.lastOrNull()?.pending == true
    val draft: Recipe? get() = versions.lastOrNull() ?: base

    /** Nombre de lignes changées et pas encore enregistrées. */
    val changeCount: Int =
        if (base == null || versions.isEmpty()) 0 else RecipeRevisions.diff(base, versions.last()).size

    /** Message dont la proposition peut être annulée : la dernière gardée et pas encore enregistrée. */
    val undoable: Int?
        get() = messages.indexOfLast { it.changes.isNotEmpty() && !it.undone }
            .takeIf { it >= 0 && versions.isNotEmpty() && !asking && !saving }
}

/**
 * Atelier de la recette (Faitout Premium, demandé le 2026-12-31) : discuter de la recette avec l'IA
 * (`recipe-ai` « revise »), voir chaque changement proposé, puis enregistrer dans la recette ou dans
 * une copie. Les propositions s'ajoutent à un brouillon ; rien n'est écrit avant « Enregistrer ».
 */
@HiltViewModel
class RecipeWorkshopViewModel @Inject constructor(
    private val recipeAi: RecipeAi,
    private val editRecipe: EditRecipe,
    private val createRecipe: CreateManualRecipe,
    private val currentUser: CurrentUserProvider
) : ViewModel() {

    private val _state = MutableStateFlow(WorkshopUi())
    val state: StateFlow<WorkshopUi> = _state.asStateFlow()

    /** Ouvre l'atelier ; sans brouillon, il repart de la recette telle qu'elle est maintenant. */
    fun open(recipe: Recipe) = _state.update {
        it.copy(open = true, base = if (it.versions.isEmpty() && !it.asking) recipe else it.base)
    }

    /** Ferme la feuille ; la conversation et le brouillon restent. */
    fun close() = _state.update { it.copy(open = false) }

    /** Abandonne la conversation et les changements non enregistrés. */
    fun restart(recipe: Recipe) = _state.update {
        if (it.asking || it.saving) it else WorkshopUi(open = true, base = recipe)
    }

    fun onInput(value: String) = _state.update { it.copy(input = value.take(MAX_MESSAGE)) }

    fun send(recipe: Recipe, text: String = _state.value.input) {
        val message = text.trim()
        val ui = _state.value
        if (message.length < 2 || ui.asking || ui.saving) return
        // Sans changement en attente : toujours la recette du moment (modifiée depuis l'éditeur, par exemple).
        val base = if (ui.versions.isEmpty()) recipe else ui.base
        val messages = (ui.messages + WorkshopMessage(message)).takeLast(MAX_MESSAGES)
        _state.value = ui.copy(input = "", base = base, notice = null, previous = null, messages = messages)
        request(message)
    }

    /** Renvoie le dernier message, resté sans réponse (réseau, quota…). */
    fun retry() {
        val last = _state.value.messages.lastOrNull() ?: return
        if (last.error == null) return
        replaceLast { it.copy(error = null) }
        request(last.text)
    }

    /** Annule la dernière proposition gardée : retour au brouillon précédent. */
    fun undo() = _state.update { ui ->
        val index = ui.undoable ?: return@update ui
        ui.copy(
            versions = ui.versions.dropLast(1),
            messages = ui.messages.mapIndexed { i, m -> if (i == index) m.copy(undone = true) else m }
        )
    }

    /**
     * Enregistre le brouillon dans la recette [current], ou dans une copie titrée [copyTitle]. Refusé
     * dans la recette si elle a changé depuis (autre appareil, famille) : rien n'est écrasé.
     */
    fun save(current: Recipe, copyTitle: String?) {
        val ui = _state.value
        val base = ui.base ?: return
        val draft = ui.versions.lastOrNull() ?: return
        if (copyTitle == null && !RecipeRevisions.sameContent(base, current)) {
            notice(UiText.of(R.string.workshop_conflict), isError = true)
            return
        }
        write {
            if (copyTitle != null) {
                val owner = currentUser.currentUserId() ?: error("pas de compte")
                // Copie à soi, même d'une recette partagée par la famille ; notes telles qu'elles sont maintenant.
                val copied = RecipeRevisions.copy(draft.copy(notes = current.notes), copyTitle)
                createRecipe(copied.copy(ownerId = owner))
                WorkshopUi(
                    open = true,
                    base = current,
                    notice = UiText.of(R.string.assistant_action_copied, copyTitle)
                )
            } else {
                val saved = editRecipe(RecipeRevisions.merge(current, draft), current.origin)
                _state.value.copy(
                    base = saved,
                    versions = emptyList(),
                    notice = UiText.of(R.string.workshop_saved),
                    previous = current
                )
            }
        }
    }

    /** Rétablit la recette remplacée par le dernier enregistrement (photo et étiquettes actuelles gardées). */
    fun restore(current: Recipe) {
        val previous = _state.value.previous ?: return
        write {
            val restored = RecipeRevisions.merge(current, previous).copy(dietFlags = previous.dietFlags)
            editRecipe(restored, current.origin)
            WorkshopUi(open = true, base = restored, notice = UiText.of(R.string.workshop_restored))
        }
    }

    /** Écriture en base : [block] rend l'état d'après ; en cas d'échec, le brouillon est gardé. */
    @Suppress("TooGenericExceptionCaught")
    private fun write(block: suspend () -> WorkshopUi) {
        if (_state.value.saving || _state.value.asking) return
        _state.update { it.copy(saving = true, notice = null) }
        viewModelScope.launch {
            try {
                val next = block()
                _state.update { next.copy(open = it.open, input = it.input, saving = false, noticeIsError = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.warn("workshop_save_failed type=${e::class.simpleName}")
                notice(UiText.of(R.string.assistant_action_failed), isError = true)
            }
        }
    }

    private fun notice(text: UiText, isError: Boolean) =
        _state.update { it.copy(saving = false, notice = text, noticeIsError = isError) }

    private fun request(message: String) {
        val draft = _state.value.draft ?: return
        val history = _state.value.messages.dropLast(1).mapNotNull(::exchange)
        viewModelScope.launch {
            try {
                val revision = recipeAi.revise(draft, message, history)
                val next = revision.proposal?.let {
                    RecipeRevisions.apply(draft, it) ?: throw ImportException(ImportError.AiInvalidResponse)
                }
                val changes = next?.let { RecipeRevisions.diff(draft, it) }.orEmpty()
                _state.update { ui ->
                    if (next == null || changes.isEmpty()) ui else ui.copy(versions = ui.versions + next)
                }
                replaceLast { it.copy(revision = revision, changes = changes) }
            } catch (e: ImportException) {
                replaceLast { it.copy(error = AiMessages.of(e.importError)) }
            }
        }
    }

    /** Échange renvoyé à l'IA ; une proposition annulée est signalée, pour qu'elle ne la suppose pas faite. */
    private fun exchange(message: WorkshopMessage): AssistantExchange? {
        val answer = message.revision?.answer ?: return null
        return AssistantExchange(message.text, if (message.undone) "$UNDONE $answer" else answer)
    }

    private fun replaceLast(transform: (WorkshopMessage) -> WorkshopMessage) = _state.update { ui ->
        if (ui.messages.isEmpty()) ui else ui.copy(messages = ui.messages.dropLast(1) + transform(ui.messages.last()))
    }

    companion object {
        const val MAX_MESSAGE = 500
        private const val MAX_MESSAGES = 30
        private const val UNDONE = "[Proposition annulée par l'utilisateur.]"

        /** Demandes proposées au début, envoyées d'un geste. */
        val SUGGESTIONS = listOf(
            R.string.workshop_suggest_review,
            R.string.workshop_suggest_lighter,
            R.string.workshop_suggest_vegetarian,
            R.string.workshop_suggest_faster,
            R.string.workshop_suggest_simpler,
            R.string.workshop_suggest_clearer
        )
    }
}
