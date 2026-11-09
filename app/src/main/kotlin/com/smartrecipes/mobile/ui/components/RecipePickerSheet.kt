package com.smartrecipes.mobile.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId

object RecipePickerTestTags {
    const val SHEET = "recipe_picker_sheet"
    const val CONFIRM = "recipe_picker_confirm"
}

/**
 * Feuille de sélection de recettes de la bibliothèque (collections, liste de courses).
 * Sans [confirmLabel], chaque case agit immédiatement ; avec, la sélection est validée par le bouton.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipePickerSheet(
    title: String,
    recipes: List<Recipe>,
    selected: Set<RecipeId>,
    onToggle: (Recipe) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: () -> Unit = {}
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag(RecipePickerTestTags.SHEET)
    ) {
        Column(Modifier.navigationBarsPadding()) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
            )
            if (recipes.isEmpty()) {
                Text(
                    stringResource(R.string.picker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 24.dp)
                )
            }
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                items(recipes, key = { it.id.toString() }) { recipe ->
                    PickerRow(recipe, checked = recipe.id in selected, onToggle = { onToggle(recipe) })
                }
            }
            confirmLabel?.let {
                PrimaryButton(
                    it,
                    onClick = onConfirm,
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScreenPadding, vertical = 12.dp)
                        .testTag(RecipePickerTestTags.CONFIRM)
                )
            }
        }
    }
}

@Composable
private fun PickerRow(recipe: Recipe, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onToggle)
            .padding(horizontal = ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RecipeThumb(
            seed = recipe.id.toString(),
            modifier = Modifier.size(48.dp),
            iconSize = 22.dp,
            cornerRadius = 12.dp,
            imagePath = recipe.thumbPath ?: recipe.imagePath
        )
        Column(Modifier.weight(1f)) {
            Text(
                recipe.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            recipe.servings?.let {
                Text(
                    pluralStringResource(R.plurals.servings_long, it, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
    }
}
