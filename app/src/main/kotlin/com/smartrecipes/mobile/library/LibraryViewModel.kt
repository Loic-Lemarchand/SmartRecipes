package com.smartrecipes.mobile.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** État de la bibliothèque (design §11.1). */
data class LibraryUiState(
    val recipes: List<Recipe> = emptyList(),
    val loading: Boolean = true,
) {
    val isEmpty: Boolean get() = !loading && recipes.isEmpty()
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    observeLibrary: ObserveLibrary,
) : ViewModel() {

    val state: StateFlow<LibraryUiState> =
        observeLibrary()
            .map { LibraryUiState(recipes = it, loading = false) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = LibraryUiState(),
            )
}
