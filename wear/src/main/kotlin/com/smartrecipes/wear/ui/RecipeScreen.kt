package com.smartrecipes.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.domain.model.IngredientId
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.wear.R

/** Actions de la fiche ; [onCook] : étape de départ et nombre de personnes choisis. */
class RecipeActions(
    val onCook: (step: Int?, servings: Int?) -> Unit,
    val onToggleFavorite: () -> Unit,
    val onToggleIngredient: (IngredientId) -> Unit
)

/** Fiche compacte : cuisiner, personnes, ingrédients à cocher, étapes (toucher = cuisiner à partir de là). */
@Composable
fun RecipeScreen(recipe: Recipe, state: UserRecipeState?, cookingThis: Boolean, actions: RecipeActions) {
    var servings by rememberSaveable(recipe.id.toString()) { mutableStateOf(recipe.servings) }
    val checked = remember(state) { state?.checkedIngredientIds.orEmpty().toSet() }
    val lines = remember(recipe, servings) {
        recipe.ingredients.map {
            IngredientText.line(it, recipeServings = recipe.servings, requestedServings = servings)
        }
    }
    val steps = remember(recipe, servings) { recipe.steps.map { StepQuantities.text(recipe, it, servings) } }
    WatchList {
        header(UiText.Raw(recipe.title), key = "title")
        recipeSummary(recipe)?.let(::note)
        if (recipe.steps.isNotEmpty()) {
            item(key = "cook", contentType = "cook") {
                RowButton(
                    label = stringResource(if (cookingThis) R.string.watch_continue_cooking else R.string.watch_cook),
                    onClick = { actions.onCook(null, servings) },
                    icon = Icons.Rounded.PlayArrow,
                    primary = true
                )
            }
        }
        item(key = "favorite", contentType = "entry") {
            val favorite = state?.isFavorite == true
            RowButton(
                label = stringResource(if (favorite) R.string.watch_favorite_remove else R.string.watch_favorite_add),
                onClick = actions.onToggleFavorite,
                icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                iconTint = MaterialTheme.colorScheme.tertiary
            )
        }
        if (recipe.ingredients.isNotEmpty()) {
            header(UiText.of(R.string.watch_ingredients), key = "ingredients")
            servings?.let { current ->
                item(key = "servings", contentType = "servings") { ServingsRow(current) { servings = it } }
            }
            items(
                count = recipe.ingredients.size,
                key = { recipe.ingredients[it].id.toString() },
                contentType = { "ingredient" }
            ) { index ->
                val id = recipe.ingredients[index].id
                CheckboxButton(
                    checked = id in checked,
                    onCheckedChange = { actions.onToggleIngredient(id) },
                    modifier = rowModifier(),
                    transformation = rowSurface(),
                    label = { Text(lines[index], maxLines = 3, overflow = TextOverflow.Ellipsis) }
                )
            }
        }
        if (recipe.steps.isNotEmpty()) header(UiText.of(R.string.watch_steps), key = "steps")
        items(
            count = recipe.steps.size,
            key = { recipe.steps[it].id.toString() },
            contentType = { "step" }
        ) { index ->
            Card(
                onClick = { actions.onCook(index, servings) },
                modifier = rowModifier(),
                colors = CardDefaults.cardColors(),
                transformation = rowSurface()
            ) {
                Text(
                    stringResource(com.smartrecipes.shared.R.string.kitchen_step, index + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(steps[index], style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** « − 4 pers. + » : les quantités affichées suivent, et la cuisine démarre avec ce nombre. */
@Composable
private fun ServingsRow(servings: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundButton(Icons.Rounded.Remove, stringResource(R.string.watch_servings_less), servings > 1) {
            onChange(servings - 1)
        }
        Text(
            pluralStringResource(R.plurals.watch_servings, servings, servings),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        RoundButton(Icons.Rounded.Add, stringResource(R.string.watch_servings_more), servings < MAX_SERVINGS) {
            onChange(servings + 1)
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description)
    }
}

private const val MAX_SERVINGS = 50
