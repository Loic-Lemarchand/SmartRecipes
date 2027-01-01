package com.smartrecipes.mobile.pinned

import android.content.Context
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.UserStateRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** Que faire d'une recette épinglée une fois terminée (réglage de l'appareil). */
enum class AfterCooking { ASK, UNPIN, KEEP }

/** Recette épinglée tout juste terminée : « La désépingler ? ». */
data class UnpinQuestion(val recipeId: RecipeId, val title: String)

/**
 * Recettes épinglées « à faire » (2027-01-01). L'épingle suit le compte (`user_recipe_state`) ; la
 * question de fin de recette est partagée par toute l'application, car la fiche peut être quittée
 * entre-temps. « Ne plus demander » retient la réponse donnée, modifiable dans les Réglages.
 */
@Singleton
class PinnedRecipes @Inject constructor(
    @ApplicationContext context: Context,
    private val userStates: UserStateRepository
) {
    private val prefs = context.getSharedPreferences("pinned", Context.MODE_PRIVATE)
    private val _afterCooking = MutableStateFlow(
        AfterCooking.entries.firstOrNull { it.name == prefs.getString(KEY, null) } ?: AfterCooking.ASK
    )
    val afterCooking: StateFlow<AfterCooking> = _afterCooking.asStateFlow()

    private val _question = MutableStateFlow<UnpinQuestion?>(null)
    val question: StateFlow<UnpinQuestion?> = _question.asStateFlow()

    fun setAfterCooking(value: AfterCooking) {
        prefs.edit().putString(KEY, value.name).apply()
        _afterCooking.value = value
    }

    suspend fun setPinned(recipeId: RecipeId, pinnedAt: Instant?) = userStates.setPinned(recipeId, pinnedAt)

    /** Recette menée à son terme : demande, désépingle ou ne fait rien, selon le réglage. */
    suspend fun onCooked(recipeId: RecipeId, title: String) {
        if (userStates.observe(recipeId).first()?.pinnedAt == null) return
        when (_afterCooking.value) {
            AfterCooking.ASK -> _question.value = UnpinQuestion(recipeId, title)
            AfterCooking.UNPIN -> setPinned(recipeId, null)
            AfterCooking.KEEP -> Unit
        }
    }

    /** Réponse à la question ; [remember] (« Ne plus demander ») la garde pour les prochaines fois. */
    suspend fun answer(unpin: Boolean, remember: Boolean) {
        val asked = _question.value ?: return
        _question.value = null
        if (remember) setAfterCooking(if (unpin) AfterCooking.UNPIN else AfterCooking.KEEP)
        if (unpin) setPinned(asked.recipeId, null)
    }

    /** Fenêtre fermée sans répondre : l'épingle reste, et la question reviendra. */
    fun dismiss() {
        _question.value = null
    }

    private companion object {
        const val KEY = "after_cooking"
    }
}
