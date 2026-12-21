package com.smartrecipes.wear.ui

import android.app.RemoteInput
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.input.RemoteInputIntentHelper
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.wear.R

enum class RecipeListKind(@androidx.annotation.StringRes val title: Int) {
    ALL(R.string.watch_my_recipes),
    FAVORITES(R.string.watch_favorites),
    RECENT(R.string.watch_recent)
}

private const val SEARCH_KEY = "query"
private const val MINUTES_PER_HOUR = 60

/** « 45 min », « 3 h », « 1 h 15 ». */
private fun duration(minutes: Int): UiText {
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    return when {
        hours == 0 -> UiText.of(R.string.watch_minutes, minutes)
        rest == 0 -> UiText.of(R.string.watch_hours, hours)
        else -> UiText.of(R.string.watch_hours_minutes, hours, rest)
    }
}

/** « 45 min · 4 pers. » */
fun recipeSummary(recipe: Recipe): UiText? {
    val minutes = recipe.totalTimeMin ?: listOfNotNull(recipe.prepTimeMin, recipe.cookTimeMin).sum().takeIf { it > 0 }
    val parts = listOfNotNull(
        minutes?.let(::duration),
        recipe.servings?.let { UiText.Plural(R.plurals.watch_servings, it) }
    )
    return parts.takeIf { it.isNotEmpty() }?.let { UiText.Joined(it) }
}

/** Toutes les recettes (avec recherche à la voix ou au clavier), les favoris ou les récentes. */
@Composable
fun RecipeListScreen(kind: RecipeListKind, library: WatchLibrary, onOpen: (Recipe) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val searchLabel = stringResource(R.string.watch_search_label)
    // Saisie du système : dictée, clavier ou écriture, au choix de l'utilisateur.
    val search = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val typed = result.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(SEARCH_KEY)
        if (typed != null) query = typed.toString().trim()
    }
    val recipes = remember(kind, library, query) {
        when (kind) {
            RecipeListKind.ALL -> library.search(query)
            RecipeListKind.FAVORITES -> library.favorites
            RecipeListKind.RECENT -> library.recent
        }
    }
    WatchList {
        header(UiText.of(kind.title), key = "title")
        if (kind == RecipeListKind.ALL && library.recipes.isNotEmpty()) {
            item(key = "search", contentType = "entry") {
                RowButton(
                    label = query.ifEmpty { stringResource(R.string.watch_search) },
                    onClick = {
                        val input = RemoteInput.Builder(SEARCH_KEY).setLabel(searchLabel).build()
                        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
                        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
                        search.launch(intent)
                    },
                    icon = Icons.Rounded.Search,
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }
        when {
            recipes.isNotEmpty() -> recipeRows(recipes, onOpen)
            query.isNotEmpty() -> note(UiText.of(R.string.watch_search_none, query))
            kind == RecipeListKind.FAVORITES -> note(UiText.of(R.string.watch_no_favorites))
            else -> note(UiText.of(R.string.watch_no_recipes))
        }
        if (query.isNotEmpty()) {
            item(key = "clear", contentType = "entry") {
                RowButton(
                    label = stringResource(R.string.watch_search_clear),
                    onClick = { query = "" },
                    icon = Icons.Rounded.Close
                )
            }
        }
    }
}

private fun TransformingLazyColumnScope.recipeRows(recipes: List<Recipe>, onOpen: (Recipe) -> Unit) = items(
    count = recipes.size,
    key = { recipes[it].id.toString() },
    contentType = { "recipe" }
) { index ->
    val recipe = recipes[index]
    RowButton(recipe.title, onClick = { onOpen(recipe) }, secondary = recipeSummary(recipe)?.asString())
}

@Composable
fun CollectionsScreen(library: WatchLibrary, onOpen: (WatchCollection) -> Unit) = WatchList {
    header(UiText.of(R.string.watch_collections), key = "title")
    items(
        count = library.collections.size,
        key = { library.collections[it].id },
        contentType = { "collection" }
    ) { index ->
        val collection = library.collections[index]
        RowButton(collection.title, onClick = { onOpen(collection) }, secondary = "${collection.recipes.size}")
    }
}

@Composable
fun CollectionScreen(collection: WatchCollection, onOpen: (Recipe) -> Unit) = WatchList {
    header(UiText.Raw(collection.title), key = "title")
    if (collection.recipes.isEmpty()) note(UiText.of(R.string.watch_collection_empty))
    recipeRows(collection.recipes, onOpen)
}
