package com.smartrecipes.mobile

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.smartrecipes.mobile.importing.OnDeviceOcr
import com.smartrecipes.mobile.sync.SyncTriggers
import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.mobile.widget.TonightWidget
import com.smartrecipes.shared.data.auth.GuestToken
import com.smartrecipes.shared.domain.repository.AuthRepository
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

    // Langue choisie dans l'application (avant Android 13 ; ensuite, le système s'en charge).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.smartrecipes.shared.i18n.AppLanguageSettings.wrap(newBase))
    }

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    // Lazy : le client Supabase n'est pas construit pendant onCreate (démarrage, tests Robolectric).
    @Inject
    lateinit var auth: Lazy<Auth>

    @Inject
    lateinit var watchAuthCoordinator: Lazy<WatchAuthCoordinator>

    @Inject
    lateinit var syncTriggers: Lazy<SyncTriggers>

    @Inject
    lateinit var authRepository: Lazy<AuthRepository>

    @Inject
    lateinit var ocr: Lazy<OnDeviceOcr>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        syncTriggers.get().start(appScope)
        // Modèle de lecture des photos (services Google Play) demandé tôt : prêt au premier import photo.
        appScope.launch(Dispatchers.Default) { ocr.get().prefetch() }
        // Widget « Ce soir » posé : il suit le planning, la bibliothèque et la liste de courses.
        TonightWidget.watch(this)
        // Connexion automatique des montres après une connexion réussie sur le téléphone (design
        // §9.3, Ex. 10.1). Une session restaurée ou rafraîchie (isNew = false) ne déclenche rien.
        appScope.launch {
            try {
                auth.get().sessionStatus.collect { status ->
                    when {
                        // Montre : compte seulement (un invité n'a pas de synchronisation entre appareils).
                        status is SessionStatus.Authenticated && status.isNew &&
                            !GuestToken.isAnonymous(status.session.accessToken) ->
                            watchAuthCoordinator.get().pushCodesToReachableWatches()
                        // Application utilisable sans compte : sans session, un invité est créé.
                        status is SessionStatus.NotAuthenticated -> authRepository.get().ensureSession()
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
