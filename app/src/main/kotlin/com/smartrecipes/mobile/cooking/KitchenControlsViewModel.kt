package com.smartrecipes.mobile.cooking

import androidx.lifecycle.ViewModel
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.kitchen.KitchenState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Accès des écrans (panneau, mini-barre, fiche) à la cuisine globale de l'application. */
@HiltViewModel
class KitchenControlsViewModel @Inject constructor(private val kitchen: CookingSessionManager) : ViewModel() {
    val state: StateFlow<KitchenState> = kitchen.state

    /** [servings] : nombre de personnes affiché sur la fiche, sinon celui de la recette. */
    fun start(recipe: Recipe, stepIndex: Int, servings: Int?) =
        kitchen.start(recipe, stepIndex, servings ?: recipe.servings)
    fun openPanel() = kitchen.openPanel()
    fun minimize() = kitchen.minimize()
    fun goTo(stepIndex: Int) = kitchen.goTo(stepIndex)
    fun finish(cooked: Boolean) = kitchen.finish(cooked)
    fun startTimer(recipe: Recipe, stepIndex: Int, seconds: Int, label: String? = null) =
        kitchen.startTimer(recipe.id.toString(), recipe.title, stepIndex, seconds, label)
    fun setServings(servings: Int) = kitchen.setServings(servings)
    fun toggleTimer(id: String) = kitchen.toggleTimer(id)
    fun addMinute(id: String) = kitchen.addMinute(id)
    fun stopTimer(id: String) = kitchen.stopTimer(id)
}
