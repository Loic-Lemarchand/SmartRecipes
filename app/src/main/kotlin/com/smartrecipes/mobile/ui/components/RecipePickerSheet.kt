package com.smartrecipes.mobile.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.library.LibrarySortOrder
import com.smartrecipes.mobile.library.LibraryViewModel
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.normalization.TagVocabulary

object RecipePickerTestTags {
    const val SHEET = "recipe_picker_sheet"
    const val CONFIRM = "recipe_picker_confirm"
    const val SEARCH = "recipe_picker_search"
    const val SORT = "recipe_picker_sort"
    fun tag(tag: String) = "recipe_picker_tag_$tag"
}

/** Recettes à choisir, avec leur texte de recherche : préparé une fois, la frappe ne fait que filtrer. */
internal class PickerLibrary(private val recipes: List<Recipe>) {
    private val haystacks = recipes.associate { it.id to LibraryViewModel.haystack(it) }

    /** Étiquettes de la bibliothèque, les plus employées d'abord. */
    val tags: List<String> = TagVocabulary.byFrequency(recipes.map { it.tags }, limit = Int.MAX_VALUE)

    /** Mêmes règles que la bibliothèque : tous les mots, toutes les étiquettes ([selectedTags] : clés). */
    fun find(query: String, selectedTags: Set<String>, sort: LibrarySortOrder): List<Recipe> {
        val words = LibraryViewModel.searchWords(query)
        val found = recipes.filter {
            LibraryViewModel.matchesTags(it, selectedTags) &&
                LibraryViewModel.matchesWords(haystacks.getValue(it.id), words)
        }
        return LibraryViewModel.sorted(found, sort)
    }
}

/**
 * Feuille de sélection de recettes de la bibliothèque (planning, collections, liste de courses, Communauté) :
 * recherche, étiquettes et tri (2027-01-01). Les recettes cochées le restent quand un filtre les cache.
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
        RecipePickerContent(
            title = title,
            recipes = recipes,
            selected = selected,
            onToggle = onToggle,
            confirmLabel = confirmLabel,
            onConfirm = onConfirm,
            // Hauteur fixe : la feuille ne saute pas quand la recherche réduit la liste.
            modifier = Modifier.fillMaxHeight(SHEET_HEIGHT).navigationBarsPadding().imePadding()
        )
    }
}

@Composable
internal fun RecipePickerContent(
    title: String,
    recipes: List<Recipe>,
    selected: Set<RecipeId>,
    onToggle: (Recipe) -> Unit,
    modifier: Modifier = Modifier,
    confirmLabel: String? = null,
    onConfirm: () -> Unit = {}
) {
    val library = remember(recipes) { PickerLibrary(recipes) }
    var query by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf(emptySet<String>()) }
    var sort by remember { mutableStateOf(LibrarySortOrder.RECENT) }
    val found = remember(library, query, tags, sort) { library.find(query, tags, sort) }
    val list = rememberLazyListState()
    // Nouvelle recherche, nouveau tri : revenir en haut de la liste.
    LaunchedEffect(query, tags, sort) { list.scrollToItem(0) }

    Column(modifier) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
        )
        if (recipes.isEmpty()) {
            PickerNote(stringResource(R.string.picker_empty))
        } else {
            PickerSearch(query, onQuery = { query = it })
            PickerFilters(
                tags = library.tags,
                selectedTags = tags,
                onTag = { key -> tags = if (key in tags) tags - key else tags + key },
                sort = sort,
                onSort = { sort = it }
            )
            if (found.isEmpty()) {
                PickerNote(stringResource(R.string.picker_no_match))
                TextButton(
                    onClick = {
                        query = ""
                        tags = emptySet()
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) { Text(stringResource(R.string.clear_all)) }
            }
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f)) {
            items(found, key = { it.id.toString() }) { recipe ->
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

@Composable
private fun PickerNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 16.dp)
    )
}

@Composable
private fun PickerSearch(query: String, onQuery: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = onQuery,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 4.dp)
            .border(1.dp, colors.outlineVariant, CircleShape)
            .testTag(RecipePickerTestTags.SEARCH),
        placeholder = {
            Text(
                stringResource(R.string.library_search_placeholder),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerLowest,
            unfocusedContainerColor = colors.surfaceContainerLowest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        )
    )
}

/** Tri, puis étiquettes à combiner, sur une seule ligne qui défile. */
@Composable
private fun PickerFilters(
    tags: List<String>,
    selectedTags: Set<String>,
    onTag: (String) -> Unit,
    sort: LibrarySortOrder,
    onSort: (LibrarySortOrder) -> Unit
) {
    var sortOpen by remember { mutableStateOf(false) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "sort") {
            Box {
                FilterChip(
                    selected = sort != LibrarySortOrder.RECENT,
                    onClick = { sortOpen = true },
                    label = { Text(stringResource(sort.label)) },
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = stringResource(R.string.sort_by),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.testTag(RecipePickerTestTags.SORT)
                )
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    LibrarySortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(stringResource(order.label)) },
                            onClick = {
                                sortOpen = false
                                onSort(order)
                            }
                        )
                    }
                }
            }
        }
        items(tags, key = { "tag-" + TagVocabulary.key(it) }) { tag ->
            val key = TagVocabulary.key(tag)
            FilterChip(
                selected = key in selectedTags,
                onClick = { onTag(key) },
                label = { Text(tag) },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.testTag(RecipePickerTestTags.tag(key))
            )
        }
    }
}

@Composable
private fun PickerRow(recipe: Recipe, checked: Boolean, onToggle: () -> Unit) {
    val details = listOfNotNull(
        LibraryViewModel.totalMinutes(recipe)?.let { formatDuration(it) },
        recipe.servings?.let { pluralStringResource(R.plurals.servings_short, it, it) },
        recipe.tags.take(ROW_TAGS).joinToString(", ").takeIf { it.isNotEmpty() }
    ).joinToString(" · ")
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (details.isNotEmpty()) {
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
    }
}

private const val SHEET_HEIGHT = 0.94f
private const val ROW_TAGS = 3
