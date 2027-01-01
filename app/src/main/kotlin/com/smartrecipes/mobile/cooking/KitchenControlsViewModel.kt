package com.smartrecipes.mobile.cooking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.pinned.PinnedRecipes
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.kitchen.KitchenState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Accès des écrans (panneau, mini-barre, fiche) à la cuisine globale de l'application. */
@HiltViewModel
class KitchenControlsViewModel @Inject constructor(
    private val kitchen: CookingSessionManager,
    private val pinned: PinnedRecipes
) : ViewModel() {
    val state: StateFlow<KitchenState> = kitchen.state

    /** [servings] : nombre de personnes affiché sur la fiche, sinon celui de la recette. */
    fun start(recipe: Recipe, stepIndex: Int, servings: Int?) =
        kitchen.start(recipe, stepIndex, servings ?: recipe.servings)
    fun openPanel() = kitchen.openPanel()
    fun minimize() = kitchen.minimize()
    fun goTo(stepIndex: Int) = kitchen.goTo(stepIndex)

    /** Termine la cuisine ; menée à son terme, une recette épinglée propose d'être désépinglée. */
    fun finish(cooked: Boolean) {
        val session = state.value.session ?: return
        kitchen.finish(cooked)
        if (cooked) viewModelScope.launch { pinned.onCooked(UUID.fromString(session.recipeId), session.title) }
    }

    fun startTimer(recipe: Recipe, stepIndex: Int, seconds: Int, label: String? = null) =
        kitchen.startTimer(recipe.id.toString(), recipe.title, stepIndex, seconds, label)
    fun setServings(servings: Int) = kitchen.setServings(servings)
    fun toggleTimer(id: String) = kitchen.toggleTimer(id)
    fun addMinute(id: String) = kitchen.addMinute(id)
    fun stopTimer(id: String) = kitchen.stopTimer(id)
}
