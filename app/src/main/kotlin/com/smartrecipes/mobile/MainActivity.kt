package com.smartrecipes.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.smartrecipes.mobile.ui.navigation.SmartRecipesNavHost
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var watchAuthCoordinator: WatchAuthCoordinator

    @Inject
    lateinit var currentUser: CurrentUserProvider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SmartRecipesTheme {
                SmartRecipesNavHost()
            }
        }
        if (savedInstanceState == null) handleDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    /**
     * `smartrecipes://open?from=wear` (bouton « Ouvrir sur le téléphone » de la montre, design
     * §9.2) : si l'utilisateur est connecté, un code est envoyé aussitôt aux montres. Les autres
     * paramètres sont ignorés ; aucun n'est interprété comme une écriture.
     */
    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != DEEP_LINK_SCHEME || data.host != HOST_OPEN) return
        if (data.getQueryParameter("from") == "wear" && currentUser.currentUserId() != null) {
            lifecycleScope.launch { watchAuthCoordinator.pushCodesToReachableWatches() }
        }
    }

    private companion object {
        const val DEEP_LINK_SCHEME = "smartrecipes"
        const val HOST_OPEN = "open"
    }
}
