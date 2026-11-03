package com.smartrecipes.mobile.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smartrecipes.mobile.auth.LoginScreen
import com.smartrecipes.mobile.create.CreateRecipeScreen
import com.smartrecipes.mobile.devices.ConnectedDevicesScreen
import com.smartrecipes.mobile.detail.RecipeDetailScreen
import com.smartrecipes.mobile.importing.ImportScreen
import com.smartrecipes.mobile.importing.ValidationScreen
import com.smartrecipes.mobile.library.LibraryScreen

/** Routes de l'application téléphone (design §13.1). */
object Routes {
    const val LOGIN = "login"
    const val LIBRARY = "library"
    const val CREATE = "create"
    const val IMPORT = "import"
    const val VALIDATION = "validation"
    const val DEVICES = "devices"
    const val DETAIL = "detail/{recipeId}"
    fun detail(recipeId: String) = "detail/$recipeId"
}

/**
 * Racine de navigation pilotée par la session (design §8). Déconnecté → connexion ; connecté →
 * bibliothèque, création, import, validation, fiche.
 */
@Composable
fun SmartRecipesNavHost(
    navController: NavHostController = rememberNavController(),
    sessionViewModel: SessionViewModel = hiltViewModel(),
) {
    val isSignedIn by sessionViewModel.isSignedIn.collectAsStateWithLifecycle()

    LaunchedEffect(isSignedIn) {
        val target = if (isSignedIn) Routes.LIBRARY else Routes.LOGIN
        navController.navigate(target) {
            popUpTo(navController.graph.startDestinationId) { inclusive = true }
            launchSingleTop = true
        }
    }

    NavHost(navController = navController, startDestination = Routes.LOGIN) {
        composable(Routes.LOGIN) { LoginScreen() }

        composable(Routes.LIBRARY) {
            LibraryScreen(
                onCreate = { navController.navigate(Routes.CREATE) },
                onImport = { navController.navigate(Routes.IMPORT) },
                onOpenDevices = { navController.navigate(Routes.DEVICES) },
                onOpenRecipe = { id -> navController.navigate(Routes.detail(id)) },
            )
        }

        composable(Routes.DEVICES) {
            ConnectedDevicesScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.CREATE) {
            CreateRecipeScreen(
                onSaved = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.IMPORT) {
            ImportScreen(
                onParsed = {
                    navController.navigate(Routes.VALIDATION) {
                        popUpTo(Routes.IMPORT) { inclusive = true }
                    }
                },
            )
        }

        composable(Routes.VALIDATION) {
            ValidationScreen(
                onSaved = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.LIBRARY) { inclusive = true }
                    }
                },
                onAbandon = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.DETAIL,
            arguments = listOf(navArgument("recipeId") { type = NavType.StringType }),
        ) {
            RecipeDetailScreen()
        }
    }
}
