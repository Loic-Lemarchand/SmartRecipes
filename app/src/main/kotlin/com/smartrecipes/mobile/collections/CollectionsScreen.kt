package com.smartrecipes.mobile.collections

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.library.TagCount
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.pressScale
import com.smartrecipes.mobile.ui.components.scaledBy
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
    val opened by viewModel.opened.collectAsStateWithLifecycle()
    LaunchedEffect(opened) {
        opened?.let { id ->
            viewModel.consumeOpened()
            onOpenCollection(id)
        }
    }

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
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                stringResource(R.string.collections_title),
                                style = MaterialTheme.typography.displaySmall,
                                modifier = Modifier.semantics { heading() }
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
        NewCollectionDialog(
            tags = state.tags,
            onConfirm = { name, tag ->
                viewModel.create(name, tag)
                creating = false
            },
            onDismiss = { creating = false }
        )
    }
}

@Composable
private fun CollectionCard(summary: CollectionSummary, onClick: () -> Unit) {
    val tint = tintFor(summary.collection.id.toString())
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = tint.background,
        contentColor = tint.content,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().height(172.dp).scaledBy(pressScale(interaction))
    ) {
        if (summary.covers.isEmpty()) {
            // Aucune recette avec photo : teinte de la collection et icône sobre.
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.CollectionsBookmark, contentDescription = null, modifier = Modifier.size(26.dp))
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

/**
 * Nouvelle collection : un nom et, au choix, une étiquette dont les recettes y sont copiées tout de
 * suite. Choisir une étiquette propose son nom tant que l'utilisateur n'en a pas tapé un autre.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewCollectionDialog(
    tags: List<TagCount>,
    onConfirm: (name: String, tag: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.collections_new)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(CreateCollection.MAX_NAME) },
                    label = { Text(stringResource(R.string.name)) },
                    placeholder = { Text(stringResource(R.string.collections_name_placeholder)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag(CollectionsTestTags.EDITOR_NAME)
                )
                if (tags.isNotEmpty()) {
                    Text(
                        stringResource(R.string.collections_fill_with_tag),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tags.take(MAX_TAG_CHOICES).forEach { choice ->
                            val selected = choice.tag == tag
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val previous = tag?.replaceFirstChar { it.uppercase() }
                                    tag = if (selected) null else choice.tag
                                    // Le nom suit l'étiquette tant qu'il est vide ou encore celui proposé.
                                    if (name.isBlank() || name == previous) {
                                        name = tag?.replaceFirstChar { it.uppercase() }.orEmpty()
                                    }
                                },
                                label = { Text("${choice.tag} · ${choice.count}") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, tag) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag(CollectionsTestTags.EDITOR_CONFIRM)
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** Étiquettes proposées dans la création : les plus employées. */
private const val MAX_TAG_CHOICES = 24

/** Dialogue de création / renommage : nom (1–60 caractères). */
@Composable
internal fun CollectionEditorDialog(
    title: String,
    confirmLabel: String,
    onConfirm: (name: String) -> Unit,
    onDismiss: () -> Unit,
    initialName: String = ""
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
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
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag(CollectionsTestTags.EDITOR_CONFIRM)
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
