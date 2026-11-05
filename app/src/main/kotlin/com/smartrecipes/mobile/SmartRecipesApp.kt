package com.smartrecipes.mobile

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.smartrecipes.mobile.sync.SyncTriggers
import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.shared.logging.AppLogger
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application téléphone SmartRecipes (point d'entrée Hilt). Fournit la configuration WorkManager
 * avec [HiltWorkerFactory] pour que les Workers puissent recevoir des dépendances injectées
 * (design §13.1, §7.3).
 */
@HiltAndroidApp
class SmartRecipesApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    // Lazy : le client Supabase n'est pas construit pendant onCreate (démarrage, tests Robolectric).
    @Inject
    lateinit var auth: Lazy<Auth>

    @Inject
    lateinit var watchAuthCoordinator: Lazy<WatchAuthCoordinator>

    @Inject
    lateinit var syncTriggers: Lazy<SyncTriggers>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        syncTriggers.get().start(appScope)
        // Connexion automatique des montres après une connexion réussie sur le téléphone (design
        // §9.3, Ex. 10.1). Une session restaurée ou rafraîchie (isNew = false) ne déclenche rien.
        appScope.launch {
            try {
                auth.get().sessionStatus.collect { status ->
                    if (status is SessionStatus.Authenticated && status.isNew) {
                        watchAuthCoordinator.get().pushCodesToReachableWatches()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                AppLogger.error("watch_auto_connect_unavailable", e)
            }
        }
    }
}
