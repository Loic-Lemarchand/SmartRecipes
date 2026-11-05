package com.smartrecipes.wear

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import com.smartrecipes.shared.wearauth.WatchSession
import com.smartrecipes.shared.wearauth.WatchSessionRedeemer
import com.smartrecipes.shared.wearauth.WearAuthPaths
import com.smartrecipes.shared.wearcooking.WearCookingCommand
import com.smartrecipes.shared.wearcooking.WearCookingState
import com.smartrecipes.wear.auth.PhoneAuthEvent
import com.smartrecipes.wear.auth.PhoneAuthEvents
import com.smartrecipes.wear.auth.PlayServicesPhoneMessenger
import com.smartrecipes.wear.auth.WatchAuthScreen
import com.smartrecipes.wear.auth.WatchAuthViewModel
import com.smartrecipes.wear.auth.WatchCodeRedeemer
import com.smartrecipes.wear.cooking.WatchCookingRepository
import com.smartrecipes.wear.cooking.WatchCookingScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var messenger: PlayServicesPhoneMessenger

    @Inject lateinit var codeRedeemer: WatchCodeRedeemer

    @Inject lateinit var watchSession: WatchSession

    @Inject lateinit var sessionRedeemer: WatchSessionRedeemer

    @Inject lateinit var phoneEvents: PhoneAuthEvents

    @Inject lateinit var cooking: WatchCookingRepository

    private val authViewModel: WatchAuthViewModel by viewModels {
        viewModelFactory {
            initializer {
                WatchAuthViewModel(
                    messenger = messenger,
                    redeemer = codeRedeemer,
                    deviceName = WatchCodeRedeemer.deviceName(),
                    hasValidSession = { watchSession.hasSession() }
                )
            }
        }
    }

    /** Relance la demande dès que le téléphone devient joignable (design §9.2). */
    private val phoneCapabilityListener = CapabilityClient.OnCapabilityChangedListener { info ->
        if (info.nodes.isNotEmpty()) authViewModel.onPhoneReachable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authViewModel.start()
        lifecycleScope.launch {
            phoneEvents.events.collect { event ->
                when (event) {
                    is PhoneAuthEvent.Token -> with(event.message) {
                        authViewModel.onTokenReceived(status, code, expiresAt, retryAfterS)
                    }
                    PhoneAuthEvent.Logout -> authViewModel.onLogout()
                }
            }
        }
        setContent {
            val state by authViewModel.state.collectAsStateWithLifecycle()
            val cookingState by cooking.state.collectAsStateWithLifecycle()
            WearApp(
                state = state,
                cooking = cookingState,
                onCookingCommand = { command ->
                    lifecycleScope.launch { if (!cooking.send(command)) toastUnreachable() }
                },
                onSignedIn = { sessionRedeemer.retryPendingRegistration(WatchCodeRedeemer.deviceName()) },
                onOpenOnPhone = { openOnPhone(Uri.parse(OPEN_ON_PHONE_URI), requirePhoneApp = true) },
                onOpenPlayStore = {
                    openOnPhone(
                        Uri.parse("market://details?id=$packageName"),
                        requirePhoneApp = false
                    )
                },
                onRetry = authViewModel::retry
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Cuisine commencée sur le téléphone pendant que l'application était fermée.
        lifecycleScope.launch { cooking.refresh() }
        Wearable.getCapabilityClient(this).addListener(phoneCapabilityListener, WearAuthPaths.CAPABILITY_PHONE)
    }

    override fun onPause() {
        Wearable.getCapabilityClient(this).removeListener(phoneCapabilityListener, WearAuthPaths.CAPABILITY_PHONE)
        super.onPause()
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
        Toast.makeText(this, "Téléphone injoignable", Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val OPEN_ON_PHONE_URI = "smartrecipes://open?from=wear"
    }
}

@Composable
private fun WearApp(
    state: WatchAuthState,
    cooking: WearCookingState,
    onCookingCommand: (WearCookingCommand) -> Unit,
    onSignedIn: suspend () -> Unit,
    onOpenOnPhone: () -> Unit,
    onOpenPlayStore: () -> Unit,
    onRetry: () -> Unit
) {
    SmartRecipesWearTheme {
        AppScaffold {
            if (cooking.active) {
                // Cuisine en cours sur le téléphone : étape et minuteurs (tâche 56).
                WatchCookingScreen(cooking, onCookingCommand)
            } else if (state is WatchAuthState.SignedIn) {
                LaunchedEffect(Unit) { onSignedIn() }
                // Écrans de consultation : étape suivante de FEAT-008 (design §11, tasks.md 45).
                ScreenScaffold {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("SmartRecipes")
                    }
                }
            } else {
                WatchAuthScreen(
                    state = state,
                    onOpenOnPhone = onOpenOnPhone,
                    onOpenPlayStore = onOpenPlayStore,
                    onRetry = onRetry
                )
            }
        }
    }
}
