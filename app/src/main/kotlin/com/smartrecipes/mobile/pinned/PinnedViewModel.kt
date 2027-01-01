package com.smartrecipes.mobile.pinned

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.suggestion.PinnedBoard
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Épingles vues par les écrans : tableau de la bibliothèque, fiche, question de fin, réglage. */
@HiltViewModel
class PinnedViewModel @Inject constructor(
    private val pinned: PinnedRecipes,
    observeLibrary: ObserveLibrary,
    userStates: UserStateRepository
) : ViewModel() {

    /** Recettes épinglées, la dernière épinglée d'abord. */
    val board: StateFlow<List<Recipe>> =
        combine(observeLibrary(), userStates.observeAll()) { all, states -> PinnedBoard.of(all, states) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Date d'épingle par recette (pour remettre l'épingle à sa place avec « Annuler »). */
    val pinnedAt: StateFlow<Map<RecipeId, Instant>> = userStates.observeAll()
        .map { states -> states.mapNotNull { s -> s.pinnedAt?.let { s.recipeId to it } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val afterCooking: StateFlow<AfterCooking> = pinned.afterCooking
    val question: StateFlow<UnpinQuestion?> = pinned.question

    fun toggle(recipeId: RecipeId) = setPinned(recipeId, if (recipeId in pinnedAt.value) null else Instant.now())

    fun setPinned(recipeId: RecipeId, at: Instant?) {
        viewModelScope.launch { pinned.setPinned(recipeId, at) }
    }

    /** Épingle [recipeIds] ; celles qui le sont déjà gardent leur place. */
    fun pinAll(recipeIds: Collection<RecipeId>) {
        val now = Instant.now()
        val missing = recipeIds.filter { it !in pinnedAt.value }
        viewModelScope.launch { missing.forEach { pinned.setPinned(it, now) } }
    }

    fun setAfterCooking(value: AfterCooking) = pinned.setAfterCooking(value)

    fun answer(unpin: Boolean, remember: Boolean) {
        viewModelScope.launch { pinned.answer(unpin, remember) }
    }

    fun dismiss() = pinned.dismiss()
}
