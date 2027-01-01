package com.smartrecipes.mobile.importing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.usecase.importing.SaveImportedRecipe
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'écran de validation d'un import (design §10.3). */
data class ValidationUiState(
    val title: String = "",
    val description: String = "",
    val ingredients: List<Ingredient> = emptyList(),
    val steps: List<Step> = emptyList(),
    val notes: String = "",
    val confidence: Double = 1.0,
    val duplicateOfId: String? = null,
    val analyzedLocally: Boolean = false,
    val isDirty: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false
) {
    val canSave: Boolean get() = title.isNotBlank() && !saving
    val showLowConfidenceBanner: Boolean get() = confidence < LOW_CONFIDENCE_THRESHOLD

    companion object {
        const val LOW_CONFIDENCE_THRESHOLD = 0.6
    }
}

sealed interface ValidationEvent {
    data class TitleChanged(val value: String) : ValidationEvent
    data class DescriptionChanged(val value: String) : ValidationEvent
    data class NotesChanged(val value: String) : ValidationEvent
    data object Save : ValidationEvent
}

/**
 * Validation d'un import (design §10.3). Lit le brouillon dans [ImportDraftHolder], laisse l'éditer,
 * puis l'enregistre via [SaveImportedRecipe] (origin=IMPORTED, visibility=PRIVATE conservés).
 */
@HiltViewModel
class ValidationViewModel @Inject constructor(
    private val draftHolder: ImportDraftHolder,
    private val saveImportedRecipe: SaveImportedRecipe
) : ViewModel() {

    private val draftRecipe: Recipe? = draftHolder.draft?.recipe

    private val _state = MutableStateFlow(
        draftHolder.draft?.let { draft ->
            ValidationUiState(
                title = draft.recipe.title,
                description = draft.recipe.description.orEmpty(),
                ingredients = draft.recipe.ingredients,
                steps = draft.recipe.steps,
                notes = draft.recipe.notes.orEmpty(),
                confidence = draft.confidence,
                duplicateOfId = draft.duplicateOfId?.toString(),
                analyzedLocally = draft.analyzedLocally
            )
        } ?: ValidationUiState()
    )
    val state: StateFlow<ValidationUiState> = _state.asStateFlow()

    fun onEvent(event: ValidationEvent) {
        when (event) {
            is ValidationEvent.TitleChanged -> _state.update { it.copy(title = event.value, isDirty = true) }
            is ValidationEvent.DescriptionChanged -> _state.update {
                it.copy(
                    description = event.value,
                    isDirty = true
                )
            }
            is ValidationEvent.NotesChanged -> _state.update { it.copy(notes = event.value, isDirty = true) }
            ValidationEvent.Save -> save()
        }
    }

    private fun save() {
        val base = draftRecipe ?: return
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val recipe = base.copy(
                title = s.title.trim(),
                description = s.description.ifBlank { null },
                notes = s.notes.trim().ifEmpty { null }
            )
            runCatching { saveImportedRecipe(recipe) }
            draftHolder.draft = null
            _state.update { it.copy(saving = false, saved = true) }
        }
    }
}
