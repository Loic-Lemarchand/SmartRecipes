package com.smartrecipes.mobile.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Mode IA avancée (`heavyAiTask`) : fonctions IA lourdes ajoutées par-dessus l'analyse des imports
 * (illustrations générées, assistant du mode cuisine, nutrition, étiquettes proposées). Activé par
 * défaut pour l'instant ; deviendra l'offre payante. Les écrans masquent ces fonctions quand il est
 * désactivé. Réglage propre à l'appareil.
 */
@Singleton
class AiMode @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _heavyAiTask = MutableStateFlow(prefs.getBoolean(KEY_HEAVY, DEFAULT_HEAVY))
    val heavyAiTask: StateFlow<Boolean> = _heavyAiTask.asStateFlow()

    fun setHeavyAiTask(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HEAVY, enabled).apply()
        _heavyAiTask.value = enabled
    }

    companion object {
        const val DEFAULT_HEAVY = true
        private const val PREFS = "ai_mode"
        private const val KEY_HEAVY = "heavy_ai_task"
    }
}
