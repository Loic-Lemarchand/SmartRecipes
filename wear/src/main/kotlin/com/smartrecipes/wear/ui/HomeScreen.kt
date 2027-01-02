package com.smartrecipes.wear.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.wear.R
import com.smartrecipes.wear.cooking.TimerChip

/** Destinations ouvertes depuis l'accueil. */
class HomeActions(
    val onOpenCooking: () -> Unit,
    val onOpenTimers: () -> Unit,
    val onResume: (ResumeCandidate) -> Unit,
    val onOpenList: (RecipeListKind) -> Unit,
    val onOpenCollections: () -> Unit,
    val onOpenShopping: () -> Unit
)

/** Accueil : d'abord ce qui cuit (ou est à reprendre), puis les recettes et les courses. */
@Composable
fun HomeScreen(library: WatchLibrary, kitchen: KitchenState, leftToBuy: Int?, actions: HomeActions) = WatchList {
    item(key = "title", contentType = "title") {
        Text("Faitout", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
    val session = kitchen.session
    if (session != null) {
        item(key = "cooking", contentType = "hero") {
            CookingCard(R.string.watch_cooking_label, session.title, session.stepIndex, session.stepCount) {
                actions.onOpenCooking()
            }
        }
    } else if (library.resume != null) {
        val resume = library.resume
        item(key = "resume", contentType = "hero") {
            CookingCard(R.string.watch_resume_label, resume.recipe.title, resume.step, resume.recipe.steps.size) {
                actions.onResume(resume)
            }
        }
    }
    kitchen.mostUrgent?.let { timer ->
        item(key = "timer", contentType = "timer") { TimerChip(timer, actions.onOpenTimers, rowModifier()) }
    }
    entry("recipes", R.string.watch_my_recipes, Icons.AutoMirrored.Rounded.MenuBook, library.count(library.recipes)) {
        actions.onOpenList(RecipeListKind.ALL)
    }
    if (library.favorites.isNotEmpty()) {
        item(key = "favorites", contentType = "entry") {
            RowButton(
                label = stringResource(R.string.watch_favorites),
                onClick = { actions.onOpenList(RecipeListKind.FAVORITES) },
                secondary = library.count(library.favorites),
                icon = Icons.Rounded.Favorite,
                iconTint = MaterialTheme.colorScheme.tertiary
            )
        }
    }
    item(key = "shopping", contentType = "entry") {
        RowButton(
            label = stringResource(R.string.watch_shopping),
            onClick = actions.onOpenShopping,
            secondary = leftToBuy?.takeIf { it > 0 }
                ?.let { pluralStringResource(R.plurals.watch_left_to_buy, it, it) },
            icon = Icons.Rounded.ShoppingCart,
            iconTint = MaterialTheme.colorScheme.secondary
        )
    }
    if (library.recent.isNotEmpty()) {
        entry("recent", R.string.watch_recent, Icons.Rounded.History) { actions.onOpenList(RecipeListKind.RECENT) }
    }
    if (library.collections.isNotEmpty()) {
        entry(
            "collections",
            R.string.watch_collections,
            Icons.Rounded.CollectionsBookmark,
            "${library.collections.size}",
            actions.onOpenCollections
        )
    }
    if (library.loaded && library.recipes.isEmpty()) note(UiText.of(R.string.watch_syncing_recipes))
}

private fun TransformingLazyColumnScope.entry(
    key: String,
    label: Int,
    icon: ImageVector,
    secondary: String? = null,
    onClick: () -> Unit
) = item(key = key, contentType = "entry") {
    RowButton(stringResource(label), onClick, secondary = secondary, icon = icon)
}

/** Recette en cours ou à reprendre : étape, titre et avancement. */
@Composable
private fun TransformingLazyColumnItemScope.CookingCard(
    label: Int,
    title: String,
    step: Int,
    count: Int,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = rowModifier(),
        colors = CardDefaults.cardColors(
            containerColor = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer
        ),
        transformation = rowSurface()
    ) {
        Text(
            stringResource(
                label,
                stringResource(com.smartrecipes.shared.R.string.kitchen_step_of, step + 1, count)
            ),
            style = MaterialTheme.typography.labelSmall,
            color = colors.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        StepSegments(step, count)
    }
}
