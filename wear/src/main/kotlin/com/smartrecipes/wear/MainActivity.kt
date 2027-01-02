package com.smartrecipes.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import com.smartrecipes.shared.kitchen.KitchenDataLayerBridge
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import com.smartrecipes.shared.wearauth.WatchSession
import com.smartrecipes.shared.wearauth.WatchSessionRedeemer
import com.smartrecipes.shared.wearauth.WearAuthPaths
import com.smartrecipes.wear.auth.PhoneAuthEvent
import com.smartrecipes.wear.auth.PhoneAuthEvents
import com.smartrecipes.wear.auth.PlayServicesPhoneMessenger
import com.smartrecipes.wear.auth.WatchAuthScreen
import com.smartrecipes.wear.auth.WatchAuthViewModel
import com.smartrecipes.wear.auth.WatchCodeRedeemer
import com.smartrecipes.wear.cooking.WatchCookingNotifier
import com.smartrecipes.wear.sync.WatchSync
import com.smartrecipes.wear.ui.RecipeListKind
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Langue choisie dans l'application (avant Android 13 ; ensuite, le système s'en charge).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.smartrecipes.shared.i18n.AppLanguageSettings.wrap(newBase))
    }

    /*
     * Dépendances en `Lazy` : les construire (client Supabase, clé Tink du Keystore) prend plusieurs
     * secondes sur la montre. Elles sont résolues hors du thread principal ([prepare]) pendant que
     * l'écran d'accueil s'affiche, au lieu de figer le lancement.
     */
    @Inject lateinit var messengerLazy: Lazy<PlayServicesPhoneMessenger>

    @Inject lateinit var codeRedeemerLazy: Lazy<WatchCodeRedeemer>

    @Inject lateinit var watchSessionLazy: Lazy<WatchSession>

    @Inject lateinit var sessionRedeemerLazy: Lazy<WatchSessionRedeemer>

    @Inject lateinit var phoneEventsLazy: Lazy<PhoneAuthEvents>

    @Inject lateinit var kitchenSyncLazy: Lazy<KitchenDataLayerBridge>

    @Inject lateinit var watchSyncLazy: Lazy<WatchSync>

    private val messenger get() = messengerLazy.get()
    private val kitchenSync get() = kitchenSyncLazy.get()
    private val watchSync get() = watchSyncLazy.get()

    /** Vrai une fois les dépendances prêtes : avant, rien ne doit y toucher sur le thread principal. */
    private val ready = MutableStateFlow(false)

    /** Page demandée par la notification « Cuisine en cours », la fin d'un minuteur ou la tuile. */
    private val openRequests = MutableStateFlow(OpenRequest())

    /** Avance à chaque geste (doigt, couronne) ou poignet relevé : l'écran reste allumé un moment de plus. */
    private val interactions = MutableStateFlow(0)

    private val ambient = MutableStateFlow(false)
    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            ambient.value = true
        }

        override fun onExitAmbient() {
            ambient.value = false
            interactions.update { it + 1 }
        }
    }

    private val authViewModel: WatchAuthViewModel by viewModels {
        viewModelFactory {
            initializer {
                WatchAuthViewModel(
                    messenger = messenger,
                    redeemer = codeRedeemerLazy.get(),
                    deviceName = WatchCodeRedeemer.deviceName(),
                    hasValidSession = { watchSessionLazy.get().hasSession() }
                )
            }
        }
    }

    /** Relance la demande dès que le téléphone devient joignable (design §9.2). */
    private val phoneCapabilityListener = CapabilityClient.OnCapabilityChangedListener { info ->
        if (ready.value && info.nodes.isNotEmpty()) authViewModel.onPhoneReachable()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bibliothèque absente hors d'une vraie montre (tests) : l'observateur planterait.
        if (packageManager.systemSharedLibraryNames?.contains(WEARABLE_LIBRARY) == true) {
            lifecycle.addObserver(AmbientLifecycleObserver(this, ambientCallback))
        }
        setContent {
            val isReady by ready.collectAsStateWithLifecycle()
            SmartRecipesWearTheme {
                AppScaffold {
                    if (isReady) WatchContent() else StartupScreen()
                }
            }
        }
        if (savedInstanceState == null) handleOpenRequest(intent)
        lifecycleScope.launch { prepare() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpenRequest(intent)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        interactions.update { it + 1 }
    }

    /** Activité exportée : seules les pages prévues sont acceptées. */
    private fun handleOpenRequest(intent: Intent?) {
        val route = intent?.getStringExtra(EXTRA_ROUTE)?.takeIf { it in OPENABLE_ROUTES } ?: return
        openRequests.update { OpenRequest(route, it.count + 1) }
    }

    private suspend fun prepare() {
        withContext(Dispatchers.Default) {
            listOf(
                messengerLazy,
                codeRedeemerLazy,
                watchSessionLazy,
                sessionRedeemerLazy,
                phoneEventsLazy,
                kitchenSyncLazy,
                watchSyncLazy
            ).forEach { it.get() }
        }
        authViewModel.start()
        // Recettes et cuisine en direct, avec ou sans le téléphone.
        watchSync.start()
        kitchenSync.start()
        lifecycleScope.launch {
            phoneEventsLazy.get().events.collect { event ->
                when (event) {
                    is PhoneAuthEvent.Token -> with(event.message) {
                        authViewModel.onTokenReceived(status, code, expiresAt, retryAfterS)
                    }
                    PhoneAuthEvent.Logout -> authViewModel.onLogout()
                }
            }
        }
        ready.value = true
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onForeground()
    }

    @Composable
    private fun WatchContent() {
        val state by authViewModel.state.collectAsStateWithLifecycle()
        if (state is WatchAuthState.SignedIn) {
            LaunchedEffect(Unit) {
                sessionRedeemerLazy.get().retryPendingRegistration(WatchCodeRedeemer.deviceName())
                watchSync.onForeground()
                askNotificationPermission()
            }
            val request by openRequests.collectAsStateWithLifecycle()
            val isAmbient by ambient.collectAsStateWithLifecycle()
            WatchNavigation(request, isAmbient, interactions)
        } else {
            WatchAuthScreen(
                state = state,
                onOpenOnPhone = { openOnPhone(Uri.parse(OPEN_ON_PHONE_URI), requirePhoneApp = true) },
                onOpenPlayStore = {
                    openOnPhone(Uri.parse("market://details?id=$packageName"), requirePhoneApp = false)
                },
                onRetry = authViewModel::retry
            )
        }
    }

    override fun onResume() {
        super.onResume()
        WatchCookingNotifier.appVisible.value = true
        Wearable.getCapabilityClient(this).addListener(phoneCapabilityListener, WearAuthPaths.CAPABILITY_PHONE)
        // Au premier lancement, [prepare] s'en charge une fois les dépendances prêtes.
        if (ready.value) onForeground()
    }

    private fun onForeground() {
        // Cuisine commencée sur le téléphone pendant que l'application était fermée.
        lifecycleScope.launch { kitchenSync.refresh() }
        watchSync.onForeground()
    }

    override fun onPause() {
        WatchCookingNotifier.appVisible.value = false
        Wearable.getCapabilityClient(this).removeListener(phoneCapabilityListener, WearAuthPaths.CAPABILITY_PHONE)
        super.onPause()
    }

    /** Alarme des minuteurs (notification de fin) : demandé une fois, après la connexion. */
    private fun askNotificationPermission() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** `RemoteActivityHelper` vers le téléphone ; échec (nœud perdu, app absente) → toast. */
    private fun openOnPhone(uri: Uri, requirePhoneApp: Boolean) {
        lifecycleScope.launch {
            val node = if (requirePhoneApp) messenger.phoneNode() else messenger.anyConnectedNode()
            if (node == null) {
                toastUnreachable()
                return@launch
            }
            val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
            val future = RemoteActivityHelper(this@MainActivity).startRemoteActivity(intent, node.id)
            future.addListener(
                { if (runCatching { future.get() }.isFailure) toastUnreachable() },
                mainExecutor
            )
        }
    }

    private fun toastUnreachable() {
        Toast.makeText(this, getString(R.string.watch_phone_unreachable), Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Page à ouvrir ([WatchRoutes]), donnée par une notification ou la tuile. */
        const val EXTRA_ROUTE = "route"
        private const val OPEN_ON_PHONE_URI = "smartrecipes://open?from=wear"
        private const val WEARABLE_LIBRARY = "com.google.android.wearable"
        private val OPENABLE_ROUTES = setOf(
            WatchRoutes.COOKING,
            WatchRoutes.TIMERS,
            WatchRoutes.SHOPPING,
            WatchRoutes.list(RecipeListKind.ALL)
        )
    }
}

/** Affiché dès le lancement, le temps de préparer la session et la base locale. */
@Composable
private fun StartupScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Faitout", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    }
}
