package com.smartrecipes.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.smartrecipes.mobile.files.RecipeFileInbox
import com.smartrecipes.mobile.household.PendingJoin
import com.smartrecipes.mobile.kitchen.AppVisibility
import com.smartrecipes.mobile.kitchen.CookRecipeWorker
import com.smartrecipes.mobile.kitchen.PendingRecipeOpen
import com.smartrecipes.mobile.premium.PlayBilling
import com.smartrecipes.mobile.sync.SyncTriggers
import com.smartrecipes.mobile.ui.navigation.SmartRecipesNavHost
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.repository.AuthRepository
import com.smartrecipes.shared.kitchen.KitchenDataLayerBridge
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Langue choisie dans l'application (avant Android 13 ; ensuite, le système s'en charge).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.smartrecipes.shared.i18n.AppLanguageSettings.wrap(newBase))
    }

    @Inject
    lateinit var watchAuthCoordinator: WatchAuthCoordinator

    @Inject
    lateinit var currentUser: CurrentUserProvider

    @Inject
    lateinit var syncTriggers: SyncTriggers

    @Inject
    lateinit var appVisibility: AppVisibility

    @Inject
    lateinit var pendingRecipeOpen: PendingRecipeOpen

    @Inject
    lateinit var kitchenSync: KitchenDataLayerBridge

    @Inject
    lateinit var recipeFileInbox: RecipeFileInbox

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var playBilling: PlayBilling

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Cuisine en cours publiée pour la montre (étape, minuteurs) ; sans effet si déjà démarré.
        kitchenSync.start()
        setContent {
            SmartRecipesTheme {
                SmartRecipesNavHost(pendingRecipeOpen = pendingRecipeOpen, recipeFileInbox = recipeFileInbox)
            }
        }
        if (savedInstanceState == null) handleDeepLink(intent)
    }

    override fun onStart() {
        super.onStart()
        // Ouverture ou retour au premier plan (Ex. 4.4).
        syncTriggers.onForeground()
        // Invité créé s'il manque (premier lancement hors ligne : réessayé ici).
        lifecycleScope.launch { authRepository.ensureSession() }
        lifecycleScope.launch { kitchenSync.refresh() }
        // Abonnement renouvelé, résilié ou acheté ailleurs : le serveur relit les achats Google Play.
        if (FeatureFlags.PREMIUM_BILLING) lifecycleScope.launch { playBilling.syncPurchases() }
        appVisibility.set(true)
    }

    override fun onStop() {
        appVisibility.set(false)
        super.onStop()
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
        // Notification « recette prête » : ouvrir la fiche.
        intent?.getStringExtra(CookRecipeWorker.EXTRA_RECIPE_ID)?.let { pendingRecipeOpen.request(it) }
        // Notification « plusieurs recettes trouvées » : ouvrir le menu de choix.
        intent?.getStringExtra(CookRecipeWorker.EXTRA_JOB_ID)?.let { pendingRecipeOpen.requestJob(it) }
        val data = intent?.data ?: return
        // Lien d'invitation (S28) : `smartrecipes://join?code=ABCD2345`.
        if (data.scheme == DEEP_LINK_SCHEME && data.host == HOST_JOIN) {
            data.getQueryParameter("code")?.let(PendingJoin::request)
            return
        }
        if (data.scheme != DEEP_LINK_SCHEME || data.host != HOST_OPEN) return
        if (data.getQueryParameter("from") == "wear" && currentUser.currentUserId() != null) {
            lifecycleScope.launch { watchAuthCoordinator.pushCodesToReachableWatches() }
        }
    }

    private companion object {
        const val DEEP_LINK_SCHEME = "smartrecipes"
        const val HOST_OPEN = "open"
        const val HOST_JOIN = "join"
    }
}
