package com.smartrecipes.mobile.importing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.usecase.importing.StartTextImport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** État de l'écran d'import texte (design §10.1). */
data class ImportUiState(
    val text: String = "",
    val importing: Boolean = false,
    val errorMessage: String? = null,
    val readyToValidate: Boolean = false,
) {
    val canImport: Boolean get() = text.trim().length >= MIN_TEXT && !importing

    companion object {
        const val MIN_TEXT = 20
    }
}

@HiltViewModel
class ImportViewModel @Inject constructor(
    private val startTextImport: StartTextImport,
    private val draftHolder: ImportDraftHolder,
) : ViewModel() {

    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    fun onTextChanged(value: String) {
        _state.update { it.copy(text = value, errorMessage = null) }
    }

    fun importText() {
        val s = _state.value
        if (!s.canImport) return
        _state.update { it.copy(importing = true, errorMessage = null) }
        viewModelScope.launch {
            val result = runCatching { startTextImport(s.text.trim()) }
            result.onSuccess { draft ->
                draftHolder.draft = draft
                _state.update { it.copy(importing = false, readyToValidate = true) }
            }.onFailure { e ->
                val message = (e as? ImportException)?.importError?.let(::messageFor)
                    ?: "Une erreur est survenue. Réessayez."
                _state.update { it.copy(importing = false, errorMessage = message) }
            }
        }
    }

    /** Remet l'état à zéro après navigation vers la validation. */
    fun consumeNavigation() {
        _state.update { it.copy(readyToValidate = false) }
    }

    private fun messageFor(error: ImportError): String = when (error) {
        is ImportError.NoRecipeFound -> "Aucune recette trouvée dans ce texte."
        is ImportError.QuotaExceeded -> "Quota d'imports atteint. Réessayez plus tard."
        is ImportError.AiTimeout, is ImportError.AiUnavailable -> "Le service d'analyse est indisponible. Réessayez."
        is ImportError.Unauthorized -> "Veuillez vous reconnecter."
        is ImportError.Network -> "Pas de connexion. Vérifiez votre réseau."
        else -> "Impossible d'importer ce texte. Réessayez."
    }
}
