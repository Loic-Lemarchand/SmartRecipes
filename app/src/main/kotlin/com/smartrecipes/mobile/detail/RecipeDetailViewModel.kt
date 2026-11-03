package com.smartrecipes.mobile.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject

/** Détail d'une recette (design §11.5). L'id est passé par l'argument de navigation « recipeId ». */
@HiltViewModel
class RecipeDetailViewModel @Inject constructor(
    observeRecipe: ObserveRecipe,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val recipeId: String = requireNotNull(savedStateHandle["recipeId"])

    val recipe: StateFlow<Recipe?> =
        observeRecipe(UUID.fromString(recipeId))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
