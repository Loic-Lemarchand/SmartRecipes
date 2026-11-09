package com.smartrecipes.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
import com.smartrecipes.wear.cooking.WatchCookingScreen
import com.smartrecipes.wear.sync.WatchSync
import com.smartrecipes.wear.ui.HomeScreen
import com.smartrecipes.wear.ui.RecipeListKind
import com.smartrecipes.wear.ui.RecipeListScreen
import com.smartrecipes.wear.ui.RecipeScreen
import com.smartrecipes.wear.ui.ShoppingScreen
import com.smartrecipes.wear.ui.WatchViewModel
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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

    /** Incrémenté à chaque ouverture depuis la notification « Cuisine en cours ». */
    private val openCookingRequests = MutableStateFlow(0)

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
        setContent {
            val isReady by ready.collectAsStateWithLifecycle()
            SmartRecipesWearTheme {
                AppScaffold {
                    if (isReady) WatchContent() else StartupScreen()
                }
            }
        }
        handleOpenCooking(intent)
        lifecycleScope.launch { prepare() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpenCooking(intent)
    }

    private fun handleOpenCooking(intent: Intent?) {
        if (intent?.getBooleanExtra(WatchCookingNotifier.EXTRA_OPEN_COOKING, false) == true) {
            openCookingRequests.value += 1
        }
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
                watchSync.syncNow()
                askNotificationPermission()
            }
            val openCooking by openCookingRequests.collectAsStateWithLifecycle()
            WatchNavigation(openCooking)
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

    private companion object {
        const val OPEN_ON_PHONE_URI = "smartrecipes://open?from=wear"
    }
}

/** Affiché dès le lancement, le temps de préparer la session et la base locale. */
@Composable
private fun StartupScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Mijote", style = MaterialTheme.typography.titleMedium)
    }
}

/** Pages de la montre (design §12.3) ; le balayage vers la droite revient à la précédente. */
private sealed interface WatchPage {
    data object Home : WatchPage
    data class Recipes(val kind: RecipeListKind) : WatchPage
    data class RecipeCard(val id: String) : WatchPage
    data object Cooking : WatchPage
    data object Shopping : WatchPage
}

@Composable
private fun WatchNavigation(openCookingRequest: Int, viewModel: WatchViewModel = hiltViewModel()) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val kitchen by viewModel.kitchenState.collectAsStateWithLifecycle()
    val shopping by viewModel.shoppingItems.collectAsStateWithLifecycle()
    val stack = remember { mutableStateListOf<WatchPage>(WatchPage.Home) }
    fun open(page: WatchPage) {
        if (stack.last() != page) stack.add(page)
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    BackHandler(enabled = stack.size > 1) { back() }

    // Recette lancée sur le téléphone : la montre ouvre aussitôt le mode cuisine.
    val cookingId = kitchen.session?.recipeId
    // Également à chaque toucher de la notification « Cuisine en cours », même revenu en arrière depuis.
    LaunchedEffect(cookingId, openCookingRequest) {
        when {
            cookingId != null -> open(WatchPage.Cooking)
            // Cuisine terminée sur le téléphone : retour à la page précédente.
            stack.last() == WatchPage.Cooking && kitchen.timers.isEmpty() -> back()
        }
    }

    when (val page = stack.last()) {
        WatchPage.Home -> HomeScreen(
            library = library,
            kitchen = kitchen,
            onOpenCooking = { open(WatchPage.Cooking) },
            onResume = { resume ->
                viewModel.startCooking(resume.recipe, resume.step, resume.servings)
                open(WatchPage.Cooking)
            },
            onOpenList = { open(WatchPage.Recipes(it)) },
            onOpenShopping = { open(WatchPage.Shopping) }
        )
        is WatchPage.Recipes -> RecipeListScreen(page.kind, library) { open(WatchPage.RecipeCard(it.id.toString())) }
        is WatchPage.RecipeCard -> {
            val recipe = library.recipe(page.id)
            if (recipe == null) {
                LaunchedEffect(library.loaded) { if (library.loaded) back() }
            } else {
                val cookingThis = kitchen.session?.recipeId == page.id
                RecipeScreen(
                    recipe = recipe,
                    state = library.states[recipe.id],
                    cookingThis = cookingThis,
                    onCook = {
                        if (!cookingThis) viewModel.startCooking(recipe)
                        open(WatchPage.Cooking)
                    },
                    onToggleFavorite = { viewModel.toggleFavorite(recipe) },
                    onToggleIngredient = { viewModel.toggleIngredient(recipe, it) }
                )
            }
        }
        WatchPage.Cooking -> WatchCookingScreen(
            state = kitchen,
            recipe = kitchen.session?.recipeId?.let(library::recipe),
            kitchen = viewModel.kitchen,
            onFinished = { back() }
        )
        WatchPage.Shopping -> ShoppingScreen(shopping, viewModel::toggleShoppingItem)
    }
}
