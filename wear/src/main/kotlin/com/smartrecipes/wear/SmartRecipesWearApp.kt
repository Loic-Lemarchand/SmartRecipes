package com.smartrecipes.wear

import android.app.Application
import com.smartrecipes.shared.kitchen.KitchenDataLayerBridge
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearauth.WatchSession
import com.smartrecipes.shared.wearauth.WatchSessionRedeemer
import com.smartrecipes.wear.cooking.WatchCookingNotifier
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import kotlin.concurrent.thread

/** Application montre SmartRecipes (point d'entrée Hilt). */
@HiltAndroidApp
class SmartRecipesWearApp : Application() {

    // Langue choisie dans l'application (avant Android 13 ; ensuite, le système s'en charge).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.smartrecipes.shared.i18n.AppLanguageSettings.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        // Client Supabase, clé Tink et base locale : plusieurs secondes sur la montre. Construits dès
        // le démarrage du processus, en parallèle du chargement de l'écran (MainActivity les attend
        // hors du thread principal).
        thread(name = "smartrecipes-warmup") {
            runCatching {
                val graph = EntryPointAccessors.fromApplication(this, WarmupEntryPoint::class.java)
                graph.watchSession()
                graph.sessionRedeemer()
                graph.kitchenSync()
                // Notification « Cuisine en cours » quand le téléphone lance une recette.
                graph.cookingNotifier().start()
            }.onFailure { AppLogger.warn("warmup_failed", it) }
        }
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WarmupEntryPoint {
        fun watchSession(): WatchSession
        fun sessionRedeemer(): WatchSessionRedeemer
        fun kitchenSync(): KitchenDataLayerBridge
        fun cookingNotifier(): WatchCookingNotifier
    }
}
