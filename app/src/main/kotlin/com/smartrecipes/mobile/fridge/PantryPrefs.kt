package com.smartrecipes.mobile.fridge

import android.content.Context
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.fridge.Pantry
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * « Mon frigo dans les courses » (2026-12-07) : réglage de l'appareil, actif par défaut. Actif, ce
 * qui est dans Mon frigo ne part pas dans la liste, et y sont rangés ([Pantry]) les articles cochés
 * quand on vide la liste et les ingrédients cochés d'une recette quand on l'ajoute aux courses.
 */
@Singleton
class PantryPrefs @Inject constructor(
    @ApplicationContext context: Context,
    private val preferences: PreferencesRepository
) {
    private val prefs = context.getSharedPreferences("pantry", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY, value).apply()
        _enabled.value = value
    }

    /** Ingrédients des [selections] à ne pas acheter (déjà dans Mon frigo), vide si le réglage est coupé. */
    suspend fun skipped(selections: List<RecipeSelection>): Set<String> = if (!_enabled.value) {
        emptySet()
    } else {
        Pantry.inFridge(selections, preferences.observePreferences().first().fridgeItems)
    }

    /** Range [bought] dans Mon frigo (si le réglage est actif) ; renvoie le nombre d'aliments ajoutés. */
    suspend fun store(bought: List<String>): Int {
        if (!_enabled.value || bought.isEmpty()) return 0
        var added = 0
        preferences.updateFridge { current ->
            Pantry.withBought(current, bought).also { added = it.size - current.size }
        }
        return added
    }

    private companion object {
        const val KEY = "use_fridge"
    }
}

/** [message] suivi de « N déjà dans Mon frigo » quand des ingrédients n'ont pas été ajoutés. */
fun withFridgeNote(message: UiText, skipped: Int): UiText =
    if (skipped == 0) message else UiText.Joined(listOf(message, UiText.Plural(R.plurals.pantry_skipped, skipped)), " ")

/** [message] suivi de « N articles rangés dans Mon frigo » quand des aliments y sont entrés. */
fun withStoredNote(message: UiText, stored: Int): UiText =
    if (stored == 0) message else UiText.Joined(listOf(message, UiText.Plural(R.plurals.pantry_stored, stored)), " ")
