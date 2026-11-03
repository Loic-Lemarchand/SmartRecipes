package com.smartrecipes.mobile.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/** État de la création manuelle d'une recette (design §10.5, EX-07). */
data class CreateUiState(
    val title: String = "",
    val description: String = "",
    val servings: String = "",
    val ingredientsText: String = "",
    val stepsText: String = "",
    val saving: Boolean = false,
    val saved: Boolean = false,
) {
    val canSave: Boolean get() = title.isNotBlank() && !saving
}

sealed interface CreateEvent {
    data class TitleChanged(val v: String) : CreateEvent
    data class DescriptionChanged(val v: String) : CreateEvent
    data class ServingsChanged(val v: String) : CreateEvent
    data class IngredientsChanged(val v: String) : CreateEvent
    data class StepsChanged(val v: String) : CreateEvent
    data object Save : CreateEvent
}

/**
 * Création manuelle (design §10.5). Un ingrédient / une étape par ligne (saisie minimale).
 * `CreateManualRecipe` force origin=CREATED et visibility=PRIVATE.
 */
@HiltViewModel
class ManualCreateViewModel @Inject constructor(
    private val createManualRecipe: CreateManualRecipe,
    private val currentUser: CurrentUserProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(CreateUiState())
    val state: StateFlow<CreateUiState> = _state.asStateFlow()

    fun onEvent(event: CreateEvent) {
        when (event) {
            is CreateEvent.TitleChanged -> _state.update { it.copy(title = event.v) }
            is CreateEvent.DescriptionChanged -> _state.update { it.copy(description = event.v) }
            is CreateEvent.ServingsChanged -> _state.update { it.copy(servings = event.v.filter(Char::isDigit)) }
            is CreateEvent.IngredientsChanged -> _state.update { it.copy(ingredientsText = event.v) }
            is CreateEvent.StepsChanged -> _state.update { it.copy(stepsText = event.v) }
            CreateEvent.Save -> save()
        }
    }

    private fun save() {
        val s = _state.value
        if (!s.canSave) return
        val ownerId = currentUser.currentUserId() ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching { createManualRecipe(buildRecipe(s, ownerId)) }
            _state.update { it.copy(saving = false, saved = true) }
        }
    }

    private fun buildRecipe(s: CreateUiState, ownerId: UUID): Recipe {
        val now = Instant.now()
        val ingredients = s.ingredientsText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapIndexed { i, line ->
                Ingredient(
                    id = UUID.randomUUID(), position = i, group = null, quantity = null,
                    quantityMax = null, unit = null, name = line, note = null, originalText = line,
                    normalizedName = IngredientNameNormalizer.normalize(line),
                )
            }
        val steps = s.stepsText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapIndexed { i, line -> Step(id = UUID.randomUUID(), position = i, text = line, timerSeconds = null) }

        return Recipe(
            id = UUID.randomUUID(), ownerId = ownerId, visibility = Visibility.PRIVATE,
            origin = Origin.CREATED, forkedFromId = null, sourceUrl = null, sourceName = null,
            title = s.title.trim(), description = s.description.ifBlank { null },
            servings = s.servings.toIntOrNull(), prepTimeMin = null, cookTimeMin = null,
            totalTimeMin = null, difficulty = null, cuisine = null, imagePath = null, thumbPath = null,
            tags = emptyList(), dietFlags = emptySet(), language = null,
            ingredients = ingredients, steps = steps, cookedCount = 0, createdAt = now, updatedAt = now,
        )
    }
}
