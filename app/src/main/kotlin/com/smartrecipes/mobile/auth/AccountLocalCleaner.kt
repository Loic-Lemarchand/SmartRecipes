package com.smartrecipes.mobile.auth

import android.content.Context
import androidx.work.WorkManager
import com.smartrecipes.mobile.cooking.CookingSessionManager
import com.smartrecipes.mobile.kitchen.Kitchen
import com.smartrecipes.mobile.photos.RecipeImageLoader
import com.smartrecipes.shared.logging.AppLogger
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/**
 * Ce qui reste d'un compte HORS de la base locale, effacé à la déconnexion (2026-11-08, « à la
 * déconnexion, les recettes du compte doivent disparaître ») : imports en cours (ils
 * enregistreraient la recette chez l'invité suivant), cuisine en cours, photos en cache.
 * Chaque étape est indépendante : l'échec de l'une n'empêche pas les autres.
 */
@Singleton
class AccountLocalCleaner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val images: Lazy<RecipeImageLoader>,
    private val kitchen: Lazy<CookingSessionManager>
) {
    /** Avant l'envoi final : la cuisine en cours est close (sa progression part avec le reste). */
    fun stopActivity() {
        quietly("signout_cook_cancel_failed") { WorkManager.getInstance(context).cancelAllWorkByTag(Kitchen.COOK_TAG) }
        // Vidée ET publiée : la montre ne peut plus ranimer l'ancienne cuisine (2026-11-09).
        quietly("signout_kitchen_finish_failed") { kitchen.get().clear() }
    }

    /** Après l'effacement de la base : plus aucune photo du compte sur le téléphone. */
    suspend fun clearCaches() {
        try {
            images.get().clear()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("signout_image_cache_failed type=${e::class.simpleName}")
        }
    }

    private inline fun quietly(code: String, block: () -> Unit) {
        try {
            block()
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("$code type=${e::class.simpleName}")
        }
    }
}
