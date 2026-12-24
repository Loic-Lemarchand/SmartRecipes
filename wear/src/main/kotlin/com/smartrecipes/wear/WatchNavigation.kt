package com.smartrecipes.wear

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.wear.cooking.AmbientCooking
import com.smartrecipes.wear.cooking.KeepScreenOnWhileUsed
import com.smartrecipes.wear.cooking.TimerAlert
import com.smartrecipes.wear.cooking.WatchCookingScreen
import com.smartrecipes.wear.cooking.WatchTimersScreen
import com.smartrecipes.wear.ui.CollectionScreen
import com.smartrecipes.wear.ui.CollectionsScreen
import com.smartrecipes.wear.ui.HomeActions
import com.smartrecipes.wear.ui.HomeScreen
import com.smartrecipes.wear.ui.RecipeActions
import com.smartrecipes.wear.ui.RecipeListKind
import com.smartrecipes.wear.ui.RecipeListScreen
import com.smartrecipes.wear.ui.RecipeScreen
import com.smartrecipes.wear.ui.ShoppingScreen
import com.smartrecipes.wear.ui.WatchViewModel
import kotlinx.coroutines.flow.Flow

/** Pages de la montre (design §12.3) ; le balayage vers la droite revient à la précédente. */
object WatchRoutes {
    const val HOME = "home"
    const val COOKING = "cooking"
    const val TIMERS = "timers"
    const val SHOPPING = "shopping"
    const val COLLECTIONS = "collections"
    const val LIST = "recipes/{kind}"
    const val RECIPE = "recipe/{id}"
    const val COLLECTION = "collection/{id}"

    fun list(kind: RecipeListKind) = "recipes/${kind.name}"
    fun recipe(id: String) = "recipe/$id"
    fun collection(id: String) = "collection/$id"
}

/** Page demandée par la notification ou la tuile ; [count] distingue deux demandes de la même page. */
data class OpenRequest(val route: String? = null, val count: Int = 0)

private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

@Composable
fun WatchNavigation(
    request: OpenRequest,
    ambient: Boolean,
    interactions: Flow<Int>,
    viewModel: WatchViewModel = hiltViewModel()
) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val kitchen by viewModel.kitchenState.collectAsStateWithLifecycle()
    val shopping by viewModel.shoppingItems.collectAsStateWithLifecycle()
    val nav = rememberSwipeDismissableNavController()
    val session = kitchen.session

    Box(Modifier.fillMaxSize()) {
        SwipeDismissableNavHost(navController = nav, startDestination = WatchRoutes.HOME) {
            composable(WatchRoutes.HOME) {
                val actions = remember(nav, viewModel) {
                    HomeActions(
                        onOpenCooking = { nav.open(WatchRoutes.COOKING) },
                        onOpenTimers = { nav.open(WatchRoutes.TIMERS) },
                        // L'ouverture du mode cuisine suit le changement de recette, plus bas.
                        onResume = { viewModel.startCooking(it.recipe, it.step, it.servings) },
                        onOpenList = { nav.open(WatchRoutes.list(it)) },
                        onOpenCollections = { nav.open(WatchRoutes.COLLECTIONS) },
                        onOpenShopping = { nav.open(WatchRoutes.SHOPPING) }
                    )
                }
                HomeScreen(library, kitchen, shopping?.count { !it.isChecked }, actions)
            }
            composable(WatchRoutes.LIST) { entry ->
                val kind = entry.arguments?.getString("kind")
                RecipeListScreen(
                    RecipeListKind.entries.firstOrNull { it.name == kind } ?: RecipeListKind.ALL,
                    library
                ) {
                    nav.open(WatchRoutes.recipe(it.id.toString()))
                }
            }
            composable(WatchRoutes.COLLECTIONS) {
                CollectionsScreen(library) { nav.open(WatchRoutes.collection(it.id)) }
            }
            composable(WatchRoutes.COLLECTION) { entry ->
                val id = entry.arguments?.getString("id")
                val collection = library.collections.firstOrNull { it.id == id }
                if (collection == null) {
                    LaunchedEffect(library.loaded) { if (library.loaded) nav.popBackStack() }
                } else {
                    CollectionScreen(collection) { nav.open(WatchRoutes.recipe(it.id.toString())) }
                }
            }
            composable(WatchRoutes.RECIPE) { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                val recipe = library.recipe(id)
                if (recipe == null) {
                    LaunchedEffect(library.loaded) { if (library.loaded) nav.popBackStack() }
                } else {
                    val cookingThis = session?.recipeId == id
                    val actions = RecipeActions(
                        onCook = { step, servings ->
                            viewModel.cook(recipe, cookingThis, step, servings)
                            if (cookingThis) nav.open(WatchRoutes.COOKING)
                        },
                        onToggleFavorite = { viewModel.toggleFavorite(recipe) },
                        onToggleIngredient = { viewModel.toggleIngredient(recipe, it) }
                    )
                    RecipeScreen(recipe, library.states[recipe.id], cookingThis, actions)
                }
            }
            composable(WatchRoutes.COOKING) {
                if (session != null) {
                    WatchCookingScreen(
                        session = session,
                        state = kitchen,
                        recipe = library.recipe(session.recipeId),
                        kitchen = viewModel.kitchen,
                        onOpenTimers = { nav.open(WatchRoutes.TIMERS) }
                    )
                }
            }
            composable(WatchRoutes.TIMERS) { WatchTimersScreen(kitchen.timers, viewModel.kitchen) }
            composable(WatchRoutes.SHOPPING) { ShoppingScreen(shopping, viewModel::toggleShoppingItem) }
        }

        val cooking = session != null || kitchen.timers.isNotEmpty()
        val finished = kitchen.timers.firstOrNull { it.finished(kitchen.now) }
        if (cooking) KeepScreenOnWhileUsed(session?.stepIndex, interactions)
        when {
            ambient && cooking -> AmbientCooking(
                session = session,
                stepText = session?.let { cooked ->
                    val recipe = library.recipe(cooked.recipeId)
                    recipe?.steps?.getOrNull(cooked.stepIndex)?.let {
                        StepQuantities.text(recipe, it, cooked.servings)
                    }
                },
                timers = kitchen.timers
            )
            finished != null -> TimerAlert(finished, viewModel.kitchen)
        }
    }

    // Recette lancée ici ou sur le téléphone : le mode cuisine s'ouvre ; terminée : retour en arrière.
    LaunchedEffect(session?.recipeId) {
        when {
            session != null -> nav.open(WatchRoutes.COOKING)
            nav.currentDestination?.route == WatchRoutes.COOKING -> nav.popBackStack()
        }
    }
    // Notification ou tuile touchée, même revenu en arrière depuis.
    LaunchedEffect(request) {
        val route = request.route ?: return@LaunchedEffect
        if (route != WatchRoutes.COOKING || session != null) nav.open(route)
    }
}
