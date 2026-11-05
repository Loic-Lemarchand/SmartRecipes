package com.smartrecipes.mobile.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.shared.domain.model.Recipe

/**
 * Feuille « Étiquettes et tri » : toutes les étiquettes de la bibliothèque (posées par l'IA à la
 * cuisson, modifiables dans l'éditeur), à combiner comme filtres, et l'ordre d'affichage.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryFiltersSheet(
    state: LibraryUiState,
    onToggleTag: (String) -> Unit,
    onClearTags: () -> Unit,
    onSort: (LibrarySortOrder) -> Unit,
    onTagUntagged: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = ScreenPadding)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Étiquettes et tri", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (state.selectedTags.isNotEmpty()) TextButton(onClick = onClearTags) { Text("Tout effacer") }
            }

            SectionLabel("Étiquettes")
            if (state.tags.isEmpty()) {
                Text(
                    "Aucune étiquette pour l’instant. L’IA en pose à chaque recette qu’elle cuisine ; vous pouvez " +
                        "aussi en ajouter dans l’éditeur d’une recette.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Options(state.tags.map { "${it.tag} · ${it.count}" to it.tag }, state::isSelected, onToggleTag)
            }

            if (state.untaggedCount > 0 && state.heavyAi) {
                UntaggedCard(state.untaggedCount, state.tagging, onTagUntagged)
            }

            SectionLabel("Trier par")
            Options(
                LibrarySortOrder.entries.map { it.label to it.name },
                isSelected = { it == state.sort.name },
                onClick = { name -> onSort(LibrarySortOrder.valueOf(name)) }
            )

            PrimaryButton(
                if (state.recipes.size == 1) "Voir 1 recette" else "Voir ${state.recipes.size} recettes",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            )
        }
    }
}

/** Puces à choisir : (libellé affiché, valeur). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(options: List<Pair<String, String>>, isSelected: (String) -> Boolean, onClick: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (label, value) ->
            FilterChip(
                selected = isSelected(value),
                onClick = { onClick(value) },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                shape = RoundedCornerShape(18.dp)
            )
        }
    }
}

@Composable
private fun UntaggedCard(count: Int, progress: TaggingProgress?, onTag: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                if (count == 1) "1 recette sans étiquette" else "$count recettes sans étiquette",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            if (progress != null) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("${progress.done}/${progress.total}", style = MaterialTheme.typography.labelMedium)
            } else {
                TextButton(onClick = onTag) { Text("Étiqueter") }
            }
        }
    }
}

/** Recette en mode liste : vignette, titre, durée, personnes, premières étiquettes. */
@Composable
internal fun RecipeRow(
    recipe: Recipe,
    onClick: () -> Unit,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectableThumb(selected = selected, cornerRadius = 14.dp, modifier = Modifier.size(72.dp)) {
                RecipeThumb(
                    seed = recipe.id.toString(),
                    modifier = Modifier.fillMaxSize(),
                    iconSize = 28.dp,
                    cornerRadius = 14.dp,
                    imagePath = recipe.thumbPath ?: recipe.imagePath
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    recipe.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LibraryViewModel.totalMinutes(recipe)?.let { RowMeta(Icons.Outlined.Schedule, formatDuration(it)) }
                    recipe.servings?.let { RowMeta(Icons.Outlined.Group, "$it pers.") }
                }
                if (recipe.tags.isNotEmpty()) {
                    Text(
                        recipe.tags.take(ROW_TAGS).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private const val ROW_TAGS = 4

@Composable
private fun RowMeta(icon: ImageVector, text: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = muted)
        Text(text, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}
