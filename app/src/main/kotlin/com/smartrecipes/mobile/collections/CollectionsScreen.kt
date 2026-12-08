package com.smartrecipes.mobile.collections

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.tintFor
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.collection.CreateCollection

object CollectionsTestTags {
    const val GRID = "collections_grid"
    const val EMPTY = "collections_empty"
    const val CREATE = "collections_create"
    const val EDITOR_NAME = "collection_editor_name"
    const val EDITOR_CONFIRM = "collection_editor_confirm"
}

/** Onglet Collections : grille des collections, création (design §11.4). */
@Composable
fun CollectionsScreen(
    onOpenCollection: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CollectionsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }

    Scaffold(modifier = modifier) { padding ->
        if (state.isEmpty) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                ScreenHeader(
                    title = stringResource(R.string.collections_title),
                    large = true,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Outlined.GridView,
                        title = stringResource(R.string.collections_none),
                        message = stringResource(R.string.collections_none_detail),
                        modifier = Modifier.testTag(CollectionsTestTags.EMPTY)
                    ) {
                        PrimaryButton(
                            stringResource(R.string.collections_create),
                            onClick = { creating = true },
                            icon = Icons.Rounded.Add,
                            modifier = Modifier.testTag(CollectionsTestTags.CREATE)
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag(CollectionsTestTags.GRID),
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                countLabel(
                                    state.collections.size,
                                    R.string.collections_count_zero,
                                    R.plurals.collections_count
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                stringResource(R.string.collections_title),
                                style = MaterialTheme.typography.headlineLarge
                            )
                        }
                        CircleIconButton(
                            Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.collections_new),
                            onClick = { creating = true },
                            modifier = Modifier.testTag(CollectionsTestTags.CREATE)
                        )
                    }
                }
                items(state.collections, key = { it.collection.id.toString() }) { summary ->
                    CollectionCard(summary, onClick = { onOpenCollection(summary.collection.id.toString()) })
                }
            }
        }
    }

    if (creating) {
        CollectionEditorDialog(
            title = stringResource(R.string.collections_new),
            confirmLabel = stringResource(R.string.create),
            onConfirm = { name, emoji ->
                viewModel.create(name, emoji)
                creating = false
            },
            onDismiss = { creating = false }
        )
    }
}

@Composable
private fun CollectionCard(summary: CollectionSummary, onClick: () -> Unit) {
    val tint = tintFor(summary.collection.id.toString())
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = tint.background,
        contentColor = tint.content,
        modifier = Modifier.fillMaxWidth().height(148.dp)
    ) {
        if (summary.covers.isEmpty()) {
            // Aucune recette avec photo : teinte et emoji de la collection.
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(summary.collection.emoji ?: "📁", fontSize = 26.sp)
                }
                CollectionCardTitle(summary)
            }
        } else {
            // Photos des recettes les plus cuisinées, titre en blanc sur un dégradé sombre.
            Box(Modifier.fillMaxSize()) {
                CoverMosaic(summary.covers, Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))
                    )
                )
                CollectionCardTitle(
                    summary,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun CollectionCardTitle(
    summary: CollectionSummary,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified
) {
    Column(modifier) {
        Text(
            summary.collection.name,
            style = MaterialTheme.typography.titleSmall,
            color = color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            countLabel(summary.recipes.size, R.string.recipes_count_zero, R.plurals.recipes_count),
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}

/** 1 photo pleine, 2 côte à côte, 3 (une grande et deux petites) ou 4 en carré. */
@Composable
private fun CoverMosaic(recipes: List<Recipe>, modifier: Modifier = Modifier) {
    val gap = Arrangement.spacedBy(2.dp)
    when (recipes.size) {
        1 -> CoverTile(recipes[0], modifier)
        2 -> Row(modifier, horizontalArrangement = gap) {
            recipes.forEach { CoverTile(it, Modifier.weight(1f).fillMaxHeight()) }
        }
        3 -> Row(modifier, horizontalArrangement = gap) {
            CoverTile(recipes[0], Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
                recipes.drop(1).forEach { CoverTile(it, Modifier.weight(1f).fillMaxWidth()) }
            }
        }
        else -> Column(modifier, verticalArrangement = gap) {
            recipes.take(CollectionCovers.MAX).chunked(2).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = gap) {
                    row.forEach { CoverTile(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun CoverTile(recipe: Recipe, modifier: Modifier) {
    RecipeThumb(
        seed = recipe.id.toString(),
        modifier = modifier,
        iconSize = 24.dp,
        cornerRadius = 0.dp,
        imagePath = recipe.coverPath()
    )
}

/** « 1 recette », « 3 recettes », « Aucune recette ». */
@Composable
internal fun countLabel(count: Int, zero: Int, plural: Int): String =
    if (count == 0) stringResource(zero) else pluralStringResource(plural, count, count)

/** Dialogue de création / renommage : nom (1–60 caractères) et emoji. */
@Composable
internal fun CollectionEditorDialog(
    title: String,
    confirmLabel: String,
    onConfirm: (name: String, emoji: String?) -> Unit,
    onDismiss: () -> Unit,
    initialName: String = "",
    initialEmoji: String? = CollectionEmojis.first()
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var emoji by rememberSaveable { mutableStateOf(initialEmoji) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(CreateCollection.MAX_NAME) },
                    label = { Text(stringResource(R.string.name)) },
                    placeholder = { Text(stringResource(R.string.collections_name_placeholder)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag(CollectionsTestTags.EDITOR_NAME)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CollectionEmojis) { candidate ->
                        val selected = candidate == emoji
                        Surface(
                            onClick = { emoji = candidate },
                            shape = CircleShape,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) { Text(candidate, fontSize = 20.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, emoji) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag(CollectionsTestTags.EDITOR_CONFIRM)
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
