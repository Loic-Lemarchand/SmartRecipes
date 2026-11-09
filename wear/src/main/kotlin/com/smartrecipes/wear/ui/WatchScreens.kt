package com.smartrecipes.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.wear.R

/** Écran défilant à la couronne, commun à toutes les pages de la montre. */
@Composable
fun WatchList(resetKey: Any? = null, content: TransformingLazyColumnScope.() -> Unit) {
    // Nouvelle clé (étape suivante) : nouvel état, la page repart du haut.
    val listState = key(resetKey) { rememberTransformingLazyColumnState() }
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
    }
}

fun TransformingLazyColumnScope.header(text: String) = header(UiText.Raw(text))

fun TransformingLazyColumnScope.header(text: UiText) = item {
    ListHeader { Text(text.asString(), textAlign = TextAlign.Center) }
}

fun TransformingLazyColumnScope.note(text: String) = note(UiText.Raw(text))

fun TransformingLazyColumnScope.note(text: UiText) = item {
    Text(
        text.asString(),
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

fun TransformingLazyColumnScope.entry(
    label: String,
    secondary: String? = null,
    tonal: Boolean = false,
    onClick: () -> Unit
) = entry(UiText.Raw(label), secondary?.let(UiText::Raw), tonal, onClick)

fun TransformingLazyColumnScope.entry(
    label: UiText,
    secondary: UiText? = null,
    tonal: Boolean = false,
    onClick: () -> Unit
) = item {
    val secondaryText = secondary?.asString()
    if (tonal) {
        FilledTonalButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            secondaryLabel = secondaryText?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            label = { Text(label.asString(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        )
    } else {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            secondaryLabel = secondaryText?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            label = { Text(label.asString(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        )
    }
}

/** « 45 min · 4 pers. » */
fun recipeSummary(recipe: Recipe): UiText? {
    val minutes = recipe.totalTimeMin ?: listOfNotNull(recipe.prepTimeMin, recipe.cookTimeMin).sum().takeIf { it > 0 }
    val parts = listOfNotNull(
        minutes?.let { UiText.of(R.string.watch_minutes, it) },
        recipe.servings?.let { UiText.Plural(R.plurals.watch_servings, it) }
    )
    return parts.takeIf { it.isNotEmpty() }?.let { UiText.Joined(it) }
}

private fun stepOf(step: Int, count: Int): UiText =
    UiText.of(com.smartrecipes.shared.R.string.kitchen_step_of, step, count)

@Composable
fun HomeScreen(
    library: WatchLibrary,
    kitchen: KitchenState,
    onOpenCooking: () -> Unit,
    onResume: (ResumeCandidate) -> Unit,
    onOpenList: (RecipeListKind) -> Unit,
    onOpenShopping: () -> Unit
) = WatchList {
    header("Mijote")
    val session = kitchen.session
    when {
        session != null -> entry(
            UiText.of(R.string.watch_cooking_now, session.title),
            stepOf(session.stepIndex + 1, session.stepCount),
            onClick = onOpenCooking
        )
        library.resume != null -> library.resume.let { resume ->
            entry(
                UiText.of(R.string.watch_resume, resume.recipe.title),
                stepOf(resume.step + 1, resume.recipe.steps.size),
                onClick = { onResume(resume) }
            )
        }
        kitchen.timers.isNotEmpty() ->
            entry(
                UiText.of(R.string.watch_timers_running),
                UiText.Raw("${kitchen.timers.size}"),
                onClick = onOpenCooking
            )
    }
    entry(UiText.of(R.string.watch_my_recipes), library.count(library.recipes)?.let(UiText::Raw), tonal = true) {
        onOpenList(RecipeListKind.ALL)
    }
    entry(UiText.of(R.string.watch_favorites), library.count(library.favorites)?.let(UiText::Raw), tonal = true) {
        onOpenList(RecipeListKind.FAVORITES)
    }
    if (library.recent.isNotEmpty()) {
        entry(UiText.of(R.string.watch_recent), tonal = true) { onOpenList(RecipeListKind.RECENT) }
    }
    entry(UiText.of(R.string.watch_shopping), tonal = true, onClick = onOpenShopping)
    if (library.loaded && library.recipes.isEmpty()) note(UiText.of(R.string.watch_syncing_recipes))
}

enum class RecipeListKind(@androidx.annotation.StringRes val title: Int) {
    ALL(R.string.watch_my_recipes),
    FAVORITES(R.string.watch_favorites),
    RECENT(R.string.watch_recent_short)
}

@Composable
fun RecipeListScreen(kind: RecipeListKind, library: WatchLibrary, onOpen: (Recipe) -> Unit) = WatchList {
    header(UiText.of(kind.title))
    val recipes = when (kind) {
        RecipeListKind.ALL -> library.recipes
        RecipeListKind.FAVORITES -> library.favorites
        RecipeListKind.RECENT -> library.recent
    }
    if (recipes.isEmpty()) {
        note(
            UiText.of(if (kind == RecipeListKind.FAVORITES) R.string.watch_no_favorites else R.string.watch_no_recipes)
        )
    }
    recipes.forEach { recipe -> entry(UiText.Raw(recipe.title), recipeSummary(recipe)) { onOpen(recipe) } }
}

/** Fiche compacte (EX-73) : temps, portions, ingrédients cochables, étapes, « Cuisiner ». */
@Composable
fun RecipeScreen(
    recipe: Recipe,
    state: UserRecipeState?,
    cookingThis: Boolean,
    onCook: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleIngredient: (java.util.UUID) -> Unit
) = WatchList {
    header(recipe.title)
    recipeSummary(recipe)?.let { note(it) }
    if (recipe.steps.isNotEmpty()) {
        entry(UiText.of(if (cookingThis) R.string.watch_continue_cooking else R.string.watch_cook), onClick = onCook)
    }
    val favorite = state?.isFavorite == true
    entry(UiText.of(if (favorite) R.string.watch_favorite_remove else R.string.watch_favorite_add), tonal = true) {
        onToggleFavorite()
    }
    if (recipe.ingredients.isNotEmpty()) header(UiText.of(R.string.watch_ingredients))
    val checked = state?.checkedIngredientIds.orEmpty().toSet()
    recipe.ingredients.sortedBy { it.position }.forEach { ingredient ->
        item {
            CheckboxButton(
                checked = ingredient.id in checked,
                onCheckedChange = { onToggleIngredient(ingredient.id) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(IngredientText.line(ingredient), maxLines = 3, overflow = TextOverflow.Ellipsis) }
            )
        }
    }
    if (recipe.steps.isNotEmpty()) header(UiText.of(R.string.watch_steps))
    recipe.steps.sortedBy { it.position }.forEachIndexed { index, step ->
        item {
            Text(
                "${index + 1}. ${step.text}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Liste de courses en cours (EX-77) : appui pour cocher, cochés en bas. */
@Composable
fun ShoppingScreen(items: List<ShoppingItem>?, onToggle: (ShoppingItem) -> Unit) = WatchList {
    header(UiText.of(R.string.watch_shopping))
    when {
        items == null -> note(UiText.of(R.string.watch_loading))
        items.isEmpty() -> note(UiText.of(R.string.watch_list_empty))
    }
    items.orEmpty().forEach { item ->
        item {
            val quantity = QuantityFormatter.format(item.quantity, item.unit, UnitSystem.METRIC, null, null)
            CheckboxButton(
                checked = item.isChecked,
                onCheckedChange = { onToggle(item) },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        listOf(quantity, item.name).filter { it.isNotBlank() }.joinToString(" "),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}
