package com.smartrecipes.mobile.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.auth.AccountPrompt
import com.smartrecipes.mobile.community.CommunityMessages
import com.smartrecipes.mobile.community.CommunityRules
import com.smartrecipes.mobile.files.ExportedFile
import com.smartrecipes.mobile.files.RecipeFiles
import com.smartrecipes.shared.data.export.RecipeArchive
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.ProfileRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Issue de la publication d'une des recettes choisies. */
data class PublishLine(val title: String, val message: UiText, val ok: Boolean)

/** Publication en cours : [done] recettes traitées sur [total], [current] en relecture. */
data class BulkPublishing(val done: Int, val total: Int, val current: String?, val stopping: Boolean = false)

/** Sélection de la bibliothèque (appui long) et ses actions : supprimer, publier, exporter. */
data class LibraryActionsState(
    val selected: Set<RecipeId> = emptySet(),
    /** « Sélectionner » touché : le mode reste ouvert même sans recette cochée. */
    val selectMode: Boolean = false,
    val confirmDelete: Boolean = false,
    val deleting: Boolean = false,
    val exporting: Boolean = false,
    val exported: ExportedFile? = null,
    val askPseudo: Boolean = false,
    val savingPseudo: Boolean = false,
    val pseudoError: UiText? = null,
    val publishing: BulkPublishing? = null,
    val report: List<PublishLine>? = null,
    val message: UiText? = null
) {
    val selecting: Boolean get() = selectMode || selected.isNotEmpty()

    fun withoutSelection(): LibraryActionsState = copy(selected = emptySet(), selectMode = false)
}

@HiltViewModel
class LibraryActionsViewModel @Inject constructor(
    profiles: ProfileRepository,
    private val recipes: RecipeRepository,
    private val files: RecipeFiles,
    private val community: CommunityRepository,
    private val rules: CommunityRules,
    private val accountPrompt: AccountPrompt
) : ViewModel() {

    val pseudo: StateFlow<String> = profiles.observeProfile()
        .map { it?.username.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _state = MutableStateFlow(LibraryActionsState())
    val state: StateFlow<LibraryActionsState> = _state.asStateFlow()

    /** Ordre d'affichage de la bibliothèque, repris pour l'export et la publication. */
    private var displayOrder: List<RecipeId> = emptyList()

    fun onDisplayed(recipes: List<Recipe>) {
        displayOrder = recipes.map { it.id }
    }

    fun toggle(id: RecipeId) = _state.update { s ->
        s.copy(selected = if (id in s.selected) s.selected - id else s.selected + id)
    }

    /** « Tout » : les recettes affichées (filtres compris) ; tout décocher si elles le sont déjà. */
    fun toggleAll(visible: List<RecipeId>) = _state.update { s ->
        s.copy(selected = if (s.selected.containsAll(visible)) s.selected - visible.toSet() else s.selected + visible)
    }

    fun startSelection() = _state.update { it.copy(selectMode = true) }

    fun clearSelection() = _state.update { it.withoutSelection() }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private suspend fun selectedRecipes(): List<Recipe> {
        val ids = _state.value.selected
        val rank = displayOrder.withIndex().associate { (index, id) -> id to index }
        return recipes.observeAll().first()
            .filter { it.id in ids }
            .sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }

    // --- Supprimer -------------------------------------------------------------------------------

    fun askDelete() = _state.update { it.copy(confirmDelete = it.selected.isNotEmpty()) }

    fun dismissDelete() = _state.update { it.copy(confirmDelete = false) }

    fun delete() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val list = selectedRecipes()
            files.delete(list)
            _state.update {
                it.withoutSelection().copy(
                    deleting = false,
                    confirmDelete = false,
                    message = UiText.Plural(R.plurals.library_deleted, list.size)
                )
            }
        }
    }

    // --- Exporter --------------------------------------------------------------------------------

    fun export() {
        if (_state.value.exporting || _state.value.selected.isEmpty()) return
        if (_state.value.selected.size > RecipeArchive.MAX_RECIPES) {
            _state.update { it.copy(message = UiText.of(R.string.library_export_max, RecipeArchive.MAX_RECIPES)) }
            return
        }
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            try {
                val file = files.export(selectedRecipes())
                _state.update { it.withoutSelection().copy(exporting = false, exported = file) }
            } catch (_: IOException) {
                _state.update {
                    it.copy(
                        exporting = false,
                        message = UiText.of(R.string.export_failed)
                    )
                }
            }
        }
    }

    fun dismissExport() = _state.update { it.copy(exported = null) }

    fun saveExport(target: Uri) {
        val file = _state.value.exported ?: return
        _state.update { it.copy(exported = null) }
        viewModelScope.launch {
            val ok = files.saveTo(file, target)
            _state.update {
                it.copy(
                    message = UiText.of(if (ok) R.string.file_saved else R.string.file_save_failed)
                )
            }
        }
    }

    // --- Publier ---------------------------------------------------------------------------------

    /** « Publier » : pseudo et règles d'abord si besoin, puis une recette après l'autre. */
    fun publish() {
        if (_state.value.publishing != null || _state.value.selected.isEmpty()) return
        if (!accountPrompt.requireAccount(R.string.account_required_publish)) return
        if (pseudo.value.isBlank() || !rules.accepted) {
            _state.update { it.copy(askPseudo = true, pseudoError = null) }
            return
        }
        startPublishing()
    }

    fun dismissPseudo() = _state.update { it.copy(askPseudo = false, pseudoError = null) }

    fun confirmPseudo(value: String) {
        if (_state.value.savingPseudo) return
        _state.update { it.copy(savingPseudo = true, pseudoError = null) }
        viewModelScope.launch {
            try {
                if (value != pseudo.value) community.setPseudo(value)
                rules.accept()
                _state.update { it.copy(savingPseudo = false, askPseudo = false) }
                startPublishing()
            } catch (e: CommunityException) {
                _state.update { it.copy(savingPseudo = false, pseudoError = CommunityMessages.of(e.error)) }
            }
        }
    }

    /** Arrêter après la recette en cours de relecture (déjà envoyée au serveur). */
    fun stopPublishing() = _state.update { s -> s.copy(publishing = s.publishing?.copy(stopping = true)) }

    fun dismissReport() = _state.update { it.copy(report = null) }

    private fun startPublishing() {
        viewModelScope.launch {
            val list = selectedRecipes()
            if (list.isEmpty()) return@launch
            _state.update { it.withoutSelection().copy(publishing = BulkPublishing(0, list.size, list.first().title)) }
            val lines = mutableListOf<PublishLine>()
            var halt: UiText? = null
            list.forEachIndexed { index, recipe ->
                if (_state.value.publishing?.stopping == true) halt = halt ?: NOT_SENT
                halt?.let {
                    lines += PublishLine(recipe.title, it, ok = false)
                    return@forEachIndexed
                }
                _state.update { s -> s.copy(publishing = s.publishing?.copy(done = index, current = recipe.title)) }
                val (line, stop) = publishOne(recipe)
                lines += line
                halt = stop
            }
            _state.update { it.copy(publishing = null, report = lines) }
        }
    }

    /** Publie une recette ; renvoie sa ligne et, si la suite ne peut pas partir, pourquoi. */
    private suspend fun publishOne(recipe: Recipe): Pair<PublishLine, UiText?> = try {
        val current = community.myPublication(recipe.id)
        if (current != null && !current.outdatedBy(recipe.updatedAt)) {
            val status = CommunityMessages.status(current)
            PublishLine(recipe.title, UiText.of(R.string.library_already_published, status), ok = true) to null
        } else {
            val outcome = community.publish(recipe.id, recipe.updatedAt)
            val ok = outcome.status != PublicationStatus.AI_REJECTED
            PublishLine(recipe.title, CommunityMessages.published(outcome), ok) to null
        }
    } catch (e: CommunityException) {
        val stop = when (e.error) {
            is CommunityError.PublishLimit -> UiText.of(R.string.library_not_sent_limit)
            CommunityError.Network, CommunityError.Unauthorized, CommunityError.PseudoRequired -> NOT_SENT
            else -> null
        }
        PublishLine(recipe.title, CommunityMessages.of(e.error), ok = false) to stop
    }

    private companion object {
        val NOT_SENT = UiText.of(R.string.library_not_sent)
    }
}
