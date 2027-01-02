package com.smartrecipes.mobile.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.account.AccountScreen
import com.smartrecipes.mobile.account.FirstLaunchLegalNotice
import com.smartrecipes.mobile.account.LegalPage
import com.smartrecipes.mobile.account.LegalScreen
import com.smartrecipes.mobile.auth.AccountPromptDialog
import com.smartrecipes.mobile.auth.LoginScreen
import com.smartrecipes.mobile.auth.SignInMethodsDialogs
import com.smartrecipes.mobile.collections.CollectionDetailScreen
import com.smartrecipes.mobile.collections.CollectionsScreen
import com.smartrecipes.mobile.community.AdminScreen
import com.smartrecipes.mobile.community.CommunityScreen
import com.smartrecipes.mobile.community.PublicRecipeScreen
import com.smartrecipes.mobile.community.ReviewScreen
import com.smartrecipes.mobile.cooking.CookingMiniBar
import com.smartrecipes.mobile.cooking.KitchenControlsViewModel
import com.smartrecipes.mobile.create.RecipeEditorScreen
import com.smartrecipes.mobile.detail.RecipeDetailScreen
import com.smartrecipes.mobile.devices.ConnectedDevicesScreen
import com.smartrecipes.mobile.files.RecipeFileInbox
import com.smartrecipes.mobile.files.RecipeFileScreen
import com.smartrecipes.mobile.fridge.FridgeScreen
import com.smartrecipes.mobile.household.GroupScreen
import com.smartrecipes.mobile.household.HouseholdsScreen
import com.smartrecipes.mobile.household.PendingJoin
import com.smartrecipes.mobile.household.SharedRecipeScreen
import com.smartrecipes.mobile.importing.ImportScreen
import com.smartrecipes.mobile.importing.ValidationScreen
import com.smartrecipes.mobile.kitchen.KitchenPopup
import com.smartrecipes.mobile.kitchen.KitchenScreen
import com.smartrecipes.mobile.kitchen.PendingRecipeOpen
import com.smartrecipes.mobile.library.LibraryScreen
import com.smartrecipes.mobile.pinned.UnpinPrompt
import com.smartrecipes.mobile.planning.BatchCookingScreen
import com.smartrecipes.mobile.planning.PlanningScreen
import com.smartrecipes.mobile.premium.PremiumScreen
import com.smartrecipes.mobile.shopping.ShoppingScreen
import com.smartrecipes.shared.config.FeatureFlags

/** Routes de l'application téléphone (design §13.1). */
private val TAB_LABEL_MIN = 8.sp
private const val NAV_ENTER_MS = 260
private const val NAV_EXIT_MS = 180
private const val NAV_SCALE = 0.96f

object Routes {
    const val LOGIN = "login"
    const val LIBRARY = "library"
    const val COLLECTIONS = "collections"
    const val SHOPPING = "shopping"
    const val ACCOUNT = "account"
    const val CREATE = "create"
    const val IMPORT = "import"
    const val RECIPE_FILE = "import/file"
    const val VALIDATION = "validation"
    const val DEVICES = "devices"
    const val FRIDGE = "fridge"
    const val PLANNING = "planning"
    const val BATCH = "planning/batch/{monday}"
    const val DETAIL = "detail/{recipeId}"
    const val COLLECTION = "collection/{collectionId}"
    const val EDIT = "edit/{recipeId}"
    const val KITCHEN = "kitchen/{jobId}"
    const val COMMUNITY = "community"
    const val COMMUNITY_RECIPE = "community/recipe/{variantId}"
    const val COMMUNITY_REVIEW = "community/review"
    const val COMMUNITY_ADMIN = "community/admin"
    const val LEGAL = "legal/{page}"
    const val PREMIUM = "premium"
    const val HOUSEHOLDS = "households?code={code}"
    const val GROUP = "group/{groupId}"
    const val SHARED_RECIPE = "shared/{recipeId}"
    fun detail(recipeId: String) = "detail/$recipeId"
    fun batch(monday: String) = "planning/batch/$monday"
    fun legal(page: LegalPage) = "legal/${page.name}"
    fun collection(collectionId: String) = "collection/$collectionId"
    fun edit(recipeId: String) = "edit/$recipeId"
    fun kitchen(jobId: String) = "kitchen/$jobId"
    fun communityRecipe(variantId: String) = "community/recipe/$variantId"
    fun households(code: String? = null) = if (code == null) "households" else "households?code=$code"
    fun group(groupId: String) = "group/$groupId"
    fun sharedRecipe(recipeId: String) = "shared/$recipeId"
}

/** Onglets de la barre de navigation du bas. */
private enum class Tab(
    val route: String,
    @StringRes val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector
) {
    LIBRARY(
        Routes.LIBRARY,
        R.string.tab_recipes,
        Icons.AutoMirrored.Outlined.MenuBook,
        Icons.AutoMirrored.Rounded.MenuBook
    ),
    COLLECTIONS(Routes.COLLECTIONS, R.string.collections_title, Icons.Outlined.GridView, Icons.Rounded.GridView),
    SHOPPING(Routes.SHOPPING, R.string.shopping_title, Icons.Outlined.ShoppingCart, Icons.Rounded.ShoppingCart),
    COMMUNITY(Routes.COMMUNITY, R.string.community_title, Icons.Outlined.Groups, Icons.Rounded.Groups),
    ACCOUNT(Routes.ACCOUNT, R.string.account_title, Icons.Outlined.Settings, Icons.Rounded.Settings);

    companion object {
        /** Onglets affichés : sans la Communauté quand elle est coupée ([FeatureFlags.COMMUNITY_IN_APP]). */
        val visible: List<Tab> = entries.filter { it != COMMUNITY || FeatureFlags.COMMUNITY_IN_APP }
    }
}

/**
 * Racine de navigation pilotée par la session (design §8). Déconnecté → connexion ; connecté →
 * onglets (bibliothèque, collections, courses, compte) et écrans de détail sans barre.
 */
@Composable
fun SmartRecipesNavHost(
    navController: NavHostController = rememberNavController(),
    pendingRecipeOpen: PendingRecipeOpen? = null,
    recipeFileInbox: RecipeFileInbox? = null,
    sessionViewModel: SessionViewModel = hiltViewModel(),
    kitchenControls: KitchenControlsViewModel = hiltViewModel()
) {
    val session by sessionViewModel.isSignedIn.collectAsStateWithLifecycle()
    val isSignedIn = session == true
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Application utilisable sans compte (2026-11-07) : l'accueil est la bibliothèque ; l'écran de
    // connexion n'est ouvert qu'à la demande (Réglages, fonction réservée aux comptes) et se referme
    // dès qu'un compte est connecté.
    val accountPrompt = sessionViewModel.accountPrompt
    val guest by sessionViewModel.isGuest.collectAsStateWithLifecycle()
    LaunchedEffect(guest) {
        if (guest == false && navController.currentDestination?.route == Routes.LOGIN) {
            if (!navController.popBackStack()) navController.navigate(Routes.LIBRARY) { launchSingleTop = true }
        }
    }

    // Ouvrir une fiche sans l'empiler deux fois si elle est déjà affichée.
    val openRecipe: (String) -> Unit = { id ->
        val shown = currentRoute == Routes.DETAIL && backStackEntry?.arguments?.getString("recipeId") == id
        if (!shown) navController.navigate(Routes.detail(id)) { launchSingleTop = true }
    }

    // Lien d'invitation (S28) : ouvrir « Famille et groupes » avec le code à confirmer.
    val joinCode by PendingJoin.code.collectAsStateWithLifecycle()
    LaunchedEffect(joinCode, guest) {
        val code = joinCode ?: return@LaunchedEffect
        if (guest == null) return@LaunchedEffect
        PendingJoin.consume()
        if (accountPrompt.requireAccount(R.string.account_required_households)) {
            navController.navigate(Routes.households(code)) { launchSingleTop = true }
        }
    }

    // Notification touchée (recette prête, minuteur) : ouvrir la fiche, et le panneau si la
    // cuisine de cette recette est en cours.
    val pendingRecipe = pendingRecipeOpen?.recipeId?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(pendingRecipe, isSignedIn) {
        if (pendingRecipe != null && isSignedIn) {
            if (kitchenControls.state.value.session?.recipeId == pendingRecipe) kitchenControls.openPanel()
            openRecipe(pendingRecipe)
            pendingRecipeOpen?.consume()
        }
    }

    // Plusieurs recettes trouvées dans une source : menu de choix, sans l'empiler deux fois.
    val openKitchen: (String) -> Unit = { id ->
        val shown = currentRoute == Routes.KITCHEN && backStackEntry?.arguments?.getString("jobId") == id
        if (!shown) navController.navigate(Routes.kitchen(id))
    }
    val pendingJob = pendingRecipeOpen?.jobId?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(pendingJob, isSignedIn) {
        if (pendingJob != null && isSignedIn) {
            openKitchen(pendingJob)
            pendingRecipeOpen?.consumeJob()
        }
    }

    // Fichier de recettes ouvert ou partagé depuis une autre application : son aperçu.
    val recipeFileRequested = recipeFileInbox?.openRequested?.collectAsStateWithLifecycle()?.value == true
    LaunchedEffect(recipeFileRequested, isSignedIn) {
        if (recipeFileRequested && isSignedIn) {
            navController.navigate(Routes.RECIPE_FILE) { launchSingleTop = true }
            recipeFileInbox?.consumeOpen()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            Column {
                // Cuisine en cours et minuteurs, sur tous les écrans (sauf la connexion).
                if (isSignedIn) CookingMiniBar(onOpenRecipe = openRecipe)
                if (Tab.visible.any { it.route == currentRoute }) {
                    BottomBar(currentRoute = currentRoute) { tab ->
                        navController.navigate(tab.route) {
                            popUpTo(Routes.LIBRARY) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            // Transitions (refonte 2026-12-13) : fondu court avec un très léger zoom, au lieu du fondu
            // seul par défaut ; le retour fait l'inverse.
            NavHost(
                navController = navController,
                startDestination = Routes.LIBRARY,
                enterTransition = {
                    fadeIn(tween(NAV_ENTER_MS)) + scaleIn(tween(NAV_ENTER_MS), initialScale = NAV_SCALE)
                },
                exitTransition = { fadeOut(tween(NAV_EXIT_MS)) },
                popEnterTransition = { fadeIn(tween(NAV_ENTER_MS)) },
                popExitTransition = {
                    fadeOut(tween(NAV_EXIT_MS)) + scaleOut(tween(NAV_EXIT_MS), targetScale = NAV_SCALE)
                },
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                composable(Routes.LOGIN) {
                    LoginScreen(onOpenLegal = { page -> navController.navigate(Routes.legal(page)) })
                }

                composable(Routes.LIBRARY) {
                    LibraryScreen(
                        onCreate = { navController.navigate(Routes.CREATE) },
                        onImport = { navController.navigate(Routes.IMPORT) },
                        onOpenRecipe = { id -> navController.navigate(Routes.detail(id)) },
                        onOpenKitchen = { id -> navController.navigate(Routes.kitchen(id)) },
                        onOpenFridge = { navController.navigate(Routes.FRIDGE) },
                        onOpenCollection = { id -> navController.navigate(Routes.collection(id)) },
                        onOpenCommunityRecipe = { id -> navController.navigate(Routes.communityRecipe(id)) }
                    )
                }

                composable(Routes.FRIDGE) {
                    FridgeScreen(
                        onBack = { navController.popBackStack() },
                        onOpenRecipe = { id -> navController.navigate(Routes.detail(id)) }
                    )
                }

                composable(Routes.COLLECTIONS) {
                    CollectionsScreen(onOpenCollection = { id -> navController.navigate(Routes.collection(id)) })
                }

                composable(
                    route = Routes.COLLECTION,
                    arguments = listOf(navArgument("collectionId") { type = NavType.StringType })
                ) {
                    CollectionDetailScreen(
                        onBack = { navController.popBackStack() },
                        onOpenRecipe = { id -> navController.navigate(Routes.detail(id)) }
                    )
                }

                composable(
                    Routes.SHOPPING
                ) { ShoppingScreen(onOpenPlanning = { navController.navigate(Routes.PLANNING) }) }

                composable(Routes.PLANNING) {
                    PlanningScreen(
                        onBack = { navController.popBackStack() },
                        onOpenRecipe = { id -> navController.navigate(Routes.detail(id)) },
                        onListCreated = { navController.popBackStack() },
                        onOpenBatch = { monday -> navController.navigate(Routes.batch(monday)) },
                        onOpenShared = { id -> navController.navigate(Routes.sharedRecipe(id)) }
                    )
                }

                composable(
                    route = Routes.BATCH,
                    arguments = listOf(navArgument("monday") { type = NavType.StringType })
                ) {
                    BatchCookingScreen(onBack = { navController.popBackStack() })
                }

                composable(Routes.ACCOUNT) {
                    AccountScreen(
                        onOpenDevices = {
                            if (accountPrompt.requireAccount(R.string.account_required_watch)) {
                                navController.navigate(Routes.DEVICES)
                            }
                        },
                        onOpenHouseholds = {
                            if (accountPrompt.requireAccount(R.string.account_required_households)) {
                                navController.navigate(Routes.households())
                            }
                        },
                        onOpenAdmin = { navController.navigate(Routes.COMMUNITY_ADMIN) },
                        onOpenLogin = { navController.navigate(Routes.LOGIN) { launchSingleTop = true } },
                        onOpenLegal = { page -> navController.navigate(Routes.legal(page)) },
                        onOpenPremium = { navController.navigate(Routes.PREMIUM) { launchSingleTop = true } }
                    )
                }

                composable(Routes.PREMIUM) {
                    PremiumScreen(
                        onBack = { navController.popBackStack() },
                        onOpenLogin = { navController.navigate(Routes.LOGIN) { launchSingleTop = true } }
                    )
                }

                composable(Routes.COMMUNITY) {
                    CommunityScreen(
                        onOpenRecipe = { id -> navController.navigate(Routes.communityRecipe(id)) },
                        onOpenOwnRecipe = { id -> navController.navigate(Routes.detail(id)) },
                        onOpenReview = {
                            if (accountPrompt.requireAccount(R.string.account_required_review)) {
                                navController.navigate(Routes.COMMUNITY_REVIEW)
                            }
                        }
                    )
                }

                composable(
                    route = Routes.COMMUNITY_RECIPE,
                    arguments = listOf(navArgument("variantId") { type = NavType.StringType })
                ) {
                    PublicRecipeScreen(
                        onBack = { navController.popBackStack() },
                        onOpenCopy = { id -> navController.navigate(Routes.detail(id)) },
                        onOpenVariant = { id -> navController.navigate(Routes.communityRecipe(id)) }
                    )
                }

                composable(Routes.COMMUNITY_REVIEW) { ReviewScreen(onBack = { navController.popBackStack() }) }

                composable(Routes.LEGAL) { entry ->
                    LegalScreen(
                        page = LegalPage.fromRoute(entry.arguments?.getString("page")),
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.COMMUNITY_ADMIN) {
                    AdminScreen(
                        onBack = { navController.popBackStack() },
                        onOpenRecipe = { id -> navController.navigate(Routes.communityRecipe(id)) }
                    )
                }

                composable(
                    route = Routes.HOUSEHOLDS,
                    arguments = listOf(
                        navArgument("code") {
                            type = NavType.StringType
                            nullable = true
                        }
                    )
                ) {
                    HouseholdsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenGroup = { id -> navController.navigate(Routes.group(id.toString())) }
                    )
                }

                composable(
                    route = Routes.GROUP,
                    arguments = listOf(navArgument("groupId") { type = NavType.StringType })
                ) {
                    GroupScreen(
                        onBack = { navController.popBackStack() },
                        onOpenRecipe = { id -> navController.navigate(Routes.sharedRecipe(id.toString())) }
                    )
                }

                composable(
                    route = Routes.SHARED_RECIPE,
                    arguments = listOf(navArgument("recipeId") { type = NavType.StringType })
                ) {
                    SharedRecipeScreen(
                        onBack = { navController.popBackStack() },
                        onOpenCopy = { id ->
                            navController.popBackStack()
                            openRecipe(id.toString())
                        }
                    )
                }

                composable(Routes.DEVICES) {
                    ConnectedDevicesScreen(onBack = { navController.popBackStack() })
                }

                composable(Routes.CREATE) {
                    RecipeEditorScreen(
                        onSaved = { navController.popBackStack() },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = Routes.EDIT,
                    arguments = listOf(navArgument("recipeId") { type = NavType.StringType })
                ) {
                    RecipeEditorScreen(
                        onSaved = { navController.popBackStack() },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.IMPORT) {
                    ImportScreen(
                        onCookingStarted = { navController.popBackStack() },
                        onBack = { navController.popBackStack() },
                        onOpenRecipeFile = {
                            navController.navigate(Routes.RECIPE_FILE) { popUpTo(Routes.IMPORT) { inclusive = true } }
                        }
                    )
                }

                composable(Routes.RECIPE_FILE) {
                    RecipeFileScreen(
                        onBack = { navController.popBackStack() },
                        onDone = {
                            navController.navigate(Routes.LIBRARY) { popUpTo(Routes.LIBRARY) { inclusive = true } }
                        }
                    )
                }

                composable(Routes.VALIDATION) {
                    ValidationScreen(
                        onSaved = {
                            navController.navigate(Routes.LIBRARY) {
                                popUpTo(Routes.LIBRARY) { inclusive = true }
                            }
                        },
                        onAbandon = { navController.popBackStack() }
                    )
                }

                composable(
                    route = Routes.DETAIL,
                    arguments = listOf(navArgument("recipeId") { type = NavType.StringType })
                ) {
                    RecipeDetailScreen(
                        onBack = { navController.popBackStack() },
                        onEdit = { id -> navController.navigate(Routes.edit(id)) },
                        onOpenCommunityRecipe = { id -> navController.navigate(Routes.communityRecipe(id)) },
                        onShowLibraryTag = {
                            // Retour à la bibliothèque, qui filtre sur l'étiquette demandée.
                            if (!navController.popBackStack(Routes.LIBRARY, inclusive = false)) {
                                navController.navigate(Routes.LIBRARY) { launchSingleTop = true }
                            }
                        },
                        onOpenCollection = { id -> navController.navigate(Routes.collection(id)) },
                        onOpenPremium = { navController.navigate(Routes.PREMIUM) { launchSingleTop = true } }
                    )
                }

                composable(
                    route = Routes.KITCHEN,
                    arguments = listOf(navArgument("jobId") { type = NavType.StringType })
                ) {
                    KitchenScreen(
                        onBack = { navController.popBackStack() },
                        onReady = { id ->
                            navController.navigate(Routes.detail(id)) {
                                popUpTo(Routes.KITCHEN) { inclusive = true }
                            }
                        }
                    )
                }
            }

            AccountPromptDialog(accountPrompt) { navController.navigate(Routes.LOGIN) { launchSingleTop = true } }
            SignInMethodsDialogs(sessionViewModel.signInMethods)
            if (isSignedIn) UnpinPrompt()
            FirstLaunchLegalNotice { page -> navController.navigate(Routes.legal(page)) }

            // Fenêtre « recette prête », par-dessus tout l'écran (sauf la connexion).
            if (isSignedIn) {
                KitchenPopup(
                    onOpenRecipe = { id -> navController.navigate(Routes.detail(id)) },
                    onOpenKitchen = openKitchen,
                    // Depuis la bibliothèque, le menu de choix s'ouvre de lui-même ; ailleurs, une fenêtre le propose.
                    openChoices = currentRoute == Routes.LIBRARY,
                    shownJobId = backStackEntry?.arguments?.getString("jobId"),
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }
}

/**
 * Barre d'onglets flottante (refonte 2026-12-13) : une pilule détachée des bords, ombrée, où
 * l'onglet choisi est marqué par une pastille basilic qui s'élargit en douceur derrière son icône.
 */
@Composable
private fun BottomBar(currentRoute: String?, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
        shape = RoundedCornerShape(30.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tab.visible.forEach { tab ->
                val selected = tab.route == currentRoute
                TabItem(
                    tab = tab,
                    selected = selected,
                    onClick = { if (!selected) onSelect(tab) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun TabItem(tab: Tab, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val indicatorWidth by animateDpAsState(
        targetValue = if (selected) TAB_INDICATOR_WIDTH else TAB_INDICATOR_REST,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "tabIndicator"
    )
    val indicatorColor by animateColorAsState(
        if (selected) colors.primary else colors.primary.copy(alpha = 0f),
        label = "tabIndicatorColor"
    )
    val iconColor by animateColorAsState(
        if (selected) colors.onPrimary else colors.onSurfaceVariant,
        label = "tabIconColor"
    )
    val labelColor by animateColorAsState(
        if (selected) colors.onSurface else colors.onSurfaceVariant,
        label = "tabLabelColor"
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = indicatorWidth, height = 32.dp)
                .clip(CircleShape)
                .background(indicatorColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (selected) tab.selectedIcon else tab.icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(22.dp)
            )
        }
        // Une seule ligne : « Communauté » rétrécit un peu plutôt que de passer à la ligne.
        val base = MaterialTheme.typography.labelSmall
        val style = if (selected) base.copy(fontWeight = FontWeight.Bold) else base
        BasicText(
            stringResource(tab.label),
            style = style.copy(color = labelColor),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = TAB_LABEL_MIN, maxFontSize = style.fontSize)
        )
    }
}

private val TAB_INDICATOR_WIDTH = 56.dp
private val TAB_INDICATOR_REST = 32.dp
