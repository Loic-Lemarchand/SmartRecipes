package com.smartrecipes.mobile.fridge

import android.content.Context
import com.smartrecipes.mobile.library.LibraryViewModel
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ancienne liste « Mon frigo », gardée sur le téléphone seulement (avant la version 2 de la base).
 * Elle est versée une fois dans le compte, sans doublon, puis effacée du téléphone.
 */
@Singleton
class FridgeLegacyStore @Inject constructor(
    @ApplicationContext context: Context,
    private val preferences: PreferencesRepository
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Sans utilisateur connecté, l'ancienne liste attend la prochaine connexion. */
    suspend fun migrate() {
        val old = prefs.getString(KEY, null).orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (old.isEmpty()) {
            if (prefs.contains(KEY)) prefs.edit().remove(KEY).apply()
            return
        }
        preferences.updateFridge { current -> merge(current, old) } ?: return
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        private const val PREFS = "fridge"
        private const val KEY = "entries"

        /** [current] d'abord, puis les entrées de [extra] absentes (comparaison sans accents ni casse). */
        fun merge(current: List<String>, extra: List<String>): List<String> =
            (current + extra).distinctBy(LibraryViewModel::fold)
    }
}
