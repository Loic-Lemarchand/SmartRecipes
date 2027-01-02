package com.smartrecipes.mobile.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.collections.CollectionEditorDialog
import com.smartrecipes.mobile.community.PseudoDialog
import com.smartrecipes.mobile.files.ExportSheet
import com.smartrecipes.mobile.kitchen.CookingCard
import com.smartrecipes.mobile.pinned.PinnedBoardCard
import com.smartrecipes.mobile.pinned.PinnedViewModel
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.GlassPill
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionHeader
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.mobile.ui.components.springyClickable
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.model.Recipe
import java.time.LocalTime
import kotlinx.coroutines.launch

object LibraryTestTags {
    const val LIST = "library_list"
    const val EMPTY = "library_empty"
    const val DOWNLOADING = "library_downloading"
    const val FAB = "library_fab"
    const val SEARCH = "library_search"
    const val COOK_AGAIN = "library_cook_again"
}

/** Bibliothèque (accueil) : recherche, filtres par étiquettes, grille ou liste de recettes (design §11.1). */
@Composable
fun LibraryScreen(
    onCreate: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenKitchen: (String) -> Unit = {},
    onOpenFridge: () -> Unit = {},
    onOpenCollection: (String) -> Unit = {},
    onOpenCommunityRecipe: (String) -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
    actions: LibraryActionsViewModel = hiltViewModel(),
    pins: PinnedViewModel = hiltViewModel()
) {
    val board by pins.board.collectAsStateWithLifecycle()
    val pinnedAt by pins.pinnedAt.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tonight by viewModel.tonightIdeas.collectAsStateWithLifecycle()
    // Texte du champ tenu par Compose : chaque lettre s'affiche aussitôt, le filtrage suit en arrière-plan.
    var searchText by rememberSaveable { mutableStateOf(viewModel.query.value) }
    val selection by actions.state.collectAsStateWithLifecycle()
    val pseudo by actions.pseudo.collectAsStateWithLifecycle()
    var filtersOpen by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val created by viewModel.createdCollection.collectAsStateWithLifecycle()
    val list = state.layout == LibraryLayout.LIST
    val brand = SmartRecipesTheme.brand
    val snackbar = remember { SnackbarHostState() }
    val selecting = selection.selecting
    // « Ce soir ? » : seulement en simple consultation (ni sélection, ni recherche, ni filtre).
    val browsing = !selecting && searchText.isBlank() && state.selectedTags.isEmpty()
    val context = LocalContext.current
    val importLabel = stringResource(R.string.import_recipe)
    val visibleIds = state.recipes.map { it.id }
    val scope = rememberCoroutineScope()
    val unpin: (Recipe) -> Unit = { recipe ->
        val before = pinnedAt[recipe.id]
        pins.setPinned(recipe.id, null)
        scope.launch {
            val result = snackbar.showSnackbar(
                message = context.getString(R.string.pinned_unpinned, recipe.title),
                actionLabel = context.getString(R.string.planning_undo),
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) pins.setPinned(recipe.id, before)
        }
    }
    val pinSelection: () -> Unit = {
        val ids = selection.selected.toList()
        pins.pinAll(ids)
        actions.clearSelection()
        scope.launch {
            snackbar.showSnackbar(context.resources.getQuantityString(R.plurals.pinned_added, ids.size, ids.size))
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshTonight() }
    LaunchedEffect(state.recipes) { actions.onDisplayed(state.recipes) }
    LaunchedEffect(selection.message) {
        selection.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            actions.consumeMessage()
        }
    }
    LaunchedEffect(created) {
        created?.let { done ->
            viewModel.consumeCreatedCollection()
            val result = snackbar.showSnackbar(
                message = context.resources.getQuantityString(
                    R.plurals.collection_from_tags_done,
                    done.count,
                    done.name,
                    done.count
                ),
                actionLabel = context.getString(R.string.open),
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) onOpenCollection(done.id)
        }
    }
    BackHandler(enabled = selecting, onBack = actions::clearSelection)

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selecting) {
                SelectionActions(
                    enabled = selection.selected.isNotEmpty(),
                    exporting = selection.exporting,
                    onDelete = actions::askDelete,
                    onPin = pinSelection,
                    onPublish = actions::publish,
                    onExport = actions::export
                )
            }
        },
        floatingActionButton = {
            if (!state.isEmpty && !state.waitingForDownload && !selecting) {
                ExtendedFloatingActionButton(
                    onClick = onImport,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = {
                        Text(
                            stringResource(R.string.import_action),
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    containerColor = brand.accent,
                    contentColor = brand.onAccent,
                    shape = RoundedCornerShape(18.dp),
                    // Libellé explicite : le texte du bouton étendu n'était pas lu par TalkBack.
                    modifier = Modifier
                        .testTag(LibraryTestTags.FAB)
                        .semantics { contentDescription = importLabel }
                )
            }
        }
    ) { padding ->
        if (state.waitingForDownload) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                DownloadingRecipes(Modifier.testTag(LibraryTestTags.DOWNLOADING))
            }
            return@Scaffold
        }
        if (state.isEmpty) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    title = stringResource(R.string.library_empty),
                    message = stringResource(R.string.library_empty_detail),
                    modifier = Modifier.testTag(LibraryTestTags.EMPTY)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(
                            stringResource(R.string.import_recipe),
                            onClick = onImport,
                            icon = Icons.Rounded.Add,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SecondaryButton(
                            stringResource(R.string.write_recipe),
                            onClick = onCreate,
                            modifier = Modifier.fillMaxWidth()
                        )
                        // Mon frigo ne dépend pas des recettes : accessible même bibliothèque vide (2026-11-09).
                        SecondaryButton(
                            stringResource(R.string.fridge_title),
                            onClick = onOpenFridge,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            return@Scaffold
        }

        Box(Modifier.fillMaxSize()) {
            // Halo doux derrière l'en-tête (refonte 2026-12-13), sous la barre d'état comprise.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .background(Brush.verticalGradient(listOf(brand.glowStart, MaterialTheme.colorScheme.background)))
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag(LibraryTestTags.LIST),
                contentPadding = PaddingValues(
                    start = ScreenPadding,
                    end = ScreenPadding,
                    top = 12.dp,
                    bottom = 104.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (selecting) {
                        SelectionHeader(
                            count = selection.selected.size,
                            allSelected = visibleIds.isNotEmpty() && selection.selected.containsAll(visibleIds),
                            onClose = actions::clearSelection,
                            onToggleAll = { actions.toggleAll(visibleIds) }
                        )
                    } else {
                        Header(
                            count = state.totalCount,
                            layout = state.layout,
                            onCreate = onCreate,
                            onFridge = onOpenFridge,
                            onToggleLayout = viewModel::toggleLayout,
                            onSelect = actions::startSelection
                        )
                    }
                }
                if (state.downloading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        DownloadingBanner(Modifier.testTag(LibraryTestTags.DOWNLOADING))
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SearchField(query = searchText, onQueryChanged = {
                        searchText = it
                        viewModel.onQueryChanged(it)
                    })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    TagFilterRow(
                        state = state,
                        onHousehold = viewModel::toggleHousehold,
                        onToggle = viewModel::toggleTag,
                        onClear = viewModel::clearTags,
                        onOpenAll = { filtersOpen = true }
                    )
                }
                if (state.householdOnly && state.hiddenForHousehold > 0) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            pluralStringResource(
                                R.plurals.library_household_hidden,
                                state.hiddenForHousehold,
                                state.hiddenForHousehold
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (!selecting && state.selectedTags.isNotEmpty() && state.recipes.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        CollectionFromTags(count = state.recipes.size, onClick = { naming = true })
                    }
                }
                if (browsing && board.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PinnedBoardCard(board, onOpen = { onOpenRecipe(it.id.toString()) }, onUnpin = unpin)
                    }
                }
                if (browsing && tonight.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TonightRow(tonight, onOpen = onOpenRecipe, onOpenCommunity = onOpenCommunityRecipe)
                    }
                }
                if (browsing && (board.isNotEmpty() || tonight.isNotEmpty())) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(
                            stringResource(R.string.library_all_recipes),
                            subtitle = pluralStringResource(
                                R.plurals.recipes_count,
                                state.totalCount,
                                state.totalCount
                            ),
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
                if (state.noMatch) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.library_no_results),
                            message = stringResource(R.string.library_no_results_detail),
                            modifier = Modifier.padding(top = 32.dp)
                        )
                    }
                }
                if (!selecting) {
                    items(state.cooking, key = { "cooking-${it.id}" }) { job ->
                        CookingCard(job = job, onClick = { onOpenKitchen(job.id.toString()) })
                    }
                }
                items(
                    state.recipes,
                    key = { it.id.toString() },
                    span = { if (list) GridItemSpan(maxLineSpan) else GridItemSpan(1) }
                ) { recipe ->
                    val selected = if (selecting) recipe.id in selection.selected else null
                    val onClick = {
                        if (selecting) actions.toggle(recipe.id) else onOpenRecipe(recipe.id.toString())
                    }
                    val onLongClick = { actions.toggle(recipe.id) }
                    if (list) {
                        RecipeRow(recipe, onClick = onClick, selected = selected, onLongClick = onLongClick)
                    } else {
                        RecipeCard(recipe = recipe, onClick = onClick, selected = selected, onLongClick = onLongClick)
                    }
                }
            }
        }
    }

    SelectionDialogs(selection = selection, pseudo = pseudo, actions = actions)

    if (naming) {
        CollectionEditorDialog(
            title = stringResource(R.string.collections_new),
            confirmLabel = stringResource(R.string.create),
            initialName = collectionNameFor(state),
            onConfirm = { name ->
                viewModel.createCollectionFromFilter(name)
                naming = false
            },
            onDismiss = { naming = false }
        )
    }

    if (filtersOpen) {
        LibraryFiltersSheet(
            state = state,
            onToggleTag = viewModel::toggleTag,
            onClearTags = viewModel::clearTags,
            onSort = viewModel::onSortSelected,
            onTagUntagged = viewModel::tagUntagged,
            onDismiss = { filtersOpen = false }
        )
    }
}

/** Fenêtres des actions de la sélection : suppression, pseudo, publication, fichier exporté. */
@Composable
private fun SelectionDialogs(selection: LibraryActionsState, pseudo: String, actions: LibraryActionsViewModel) {
    if (selection.confirmDelete) {
        DeleteRecipesDialog(
            count = selection.selected.size,
            deleting = selection.deleting,
            onConfirm = actions::delete,
            onDismiss = actions::dismissDelete
        )
    }
    if (selection.askPseudo) {
        PseudoDialog(
            initial = pseudo,
            askRules = true,
            saving = selection.savingPseudo,
            error = selection.pseudoError,
            onConfirm = actions::confirmPseudo,
            onDismiss = actions::dismissPseudo
        )
    }
    selection.publishing?.let { PublishProgressDialog(progress = it, onStop = actions::stopPublishing) }
    selection.report?.let { PublishReportDialog(lines = it, onDismiss = actions::dismissReport) }
    selection.exported?.let { ExportSheet(file = it, onSave = actions::saveExport, onDismiss = actions::dismissExport) }
}

/**
 * En-tête d'accueil (refonte 2026-12-13) : salutation selon l'heure, grande question
 * « Qu'est-ce qu'on faitout ? », puis le nombre de recettes et « Sélectionner ».
 */
@Composable
private fun Header(
    count: Int,
    layout: LibraryLayout,
    onCreate: () -> Unit,
    onFridge: () -> Unit,
    onToggleLayout: () -> Unit,
    onSelect: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                greeting(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircleIconButton(
                    Icons.Outlined.Kitchen,
                    contentDescription = stringResource(R.string.fridge_title),
                    onClick = onFridge
                )
                CircleIconButton(
                    if (layout == LibraryLayout.GRID) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = stringResource(
                        if (layout == LibraryLayout.GRID) R.string.layout_list else R.string.layout_grid
                    ),
                    onClick = onToggleLayout
                )
                CircleIconButton(
                    Icons.Rounded.EditNote,
                    contentDescription = stringResource(R.string.write_recipe),
                    onClick = onCreate
                )
            }
        }
        Text(
            stringResource(R.string.library_headline),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.semantics { heading() }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.library_title) + " · " +
                    pluralStringResource(R.plurals.recipes_count, count, count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (count > 0) {
                Text(
                    " · ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.select),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onSelect)
                        .padding(horizontal = 2.dp)
                )
            }
        }
    }
}

/** « Bonjour » jusqu'à midi, « Bon après-midi » jusqu'à 18 h, « Bonsoir » ensuite. */
@Composable
private fun greeting(): String {
    val hour = remember { LocalTime.now().hour }
    return stringResource(
        when (hour) {
            in MORNING_START until NOON -> R.string.greeting_morning
            in NOON until EVENING_START -> R.string.greeting_afternoon
            else -> R.string.greeting_evening
        }
    )
}

private const val MORNING_START = 5
private const val NOON = 12
private const val EVENING_START = 18

@Composable
private fun SearchField(query: String, onQueryChanged: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChanged,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .testTag(LibraryTestTags.SEARCH),
        placeholder = { Text(stringResource(R.string.library_search_placeholder)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChanged("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

/**
 * Filtres de la bibliothèque : les étiquettes des recettes (posées par l'IA à la cuisson,
 * modifiables par l'utilisateur), les plus employées d'abord, les choisies en tête. Plusieurs
 * étiquettes se combinent (la recette doit toutes les porter). « Étiquettes et tri » ouvre la liste
 * complète et l'ordre d'affichage.
 */
@Composable
private fun TagFilterRow(
    state: LibraryUiState,
    onHousehold: () -> Unit,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onOpenAll: () -> Unit
) {
    val ordered = state.tags.sortedByDescending { state.isSelected(it.tag) }.take(QUICK_TAGS)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TagChip(stringResource(R.string.select_all), selected = state.selectedTags.isEmpty(), onClick = onClear)
        }
        if (state.householdDiets.isNotEmpty()) {
            item {
                TagChip(
                    stringResource(R.string.library_household),
                    selected = state.householdOnly,
                    onClick = onHousehold
                )
            }
        }
        items(ordered, key = { it.tag }) { (tag, _) ->
            TagChip(tag, selected = state.isSelected(tag), onClick = { onToggle(tag) })
        }
        item {
            FilterChip(
                selected = state.sort != LibrarySortOrder.RECENT,
                onClick = onOpenAll,
                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = {
                    Text(
                        stringResource(
                            if (state.sort != LibrarySortOrder.RECENT) state.sort.label else R.string.tags_and_sort
                        ),
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.height(36.dp)
            )
        }
    }
}

private const val QUICK_TAGS = 12

@Composable
private fun TagChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.height(36.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = Color.Transparent
        )
    )
}

/**
 * Carte d'une recette en grille (refonte 2026-12-13) : grande photo au format portrait avec la durée
 * en pastille, titre en police de titre, portions et première étiquette dessous. S'enfonce au toucher.
 */
@Composable
internal fun RecipeCard(
    recipe: Recipe,
    onClick: () -> Unit,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier.springyClickable(CARD_SHAPE, onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SelectableThumb(
            selected = selected,
            cornerRadius = 22.dp,
            modifier = Modifier.fillMaxWidth().aspectRatio(CARD_RATIO)
        ) {
            RecipeThumb(
                seed = recipe.id.toString(),
                modifier = Modifier.fillMaxSize(),
                iconSize = 48.dp,
                cornerRadius = 22.dp,
                imagePath = recipe.thumbPath ?: recipe.imagePath
            )
            LibraryViewModel.totalMinutes(recipe)?.let {
                GlassPill(
                    formatDuration(it),
                    icon = Icons.Outlined.Schedule,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                )
            }
        }
        Column(
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                recipe.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val details = listOfNotNull(
                recipe.servings?.let { pluralStringResource(R.plurals.servings_short, it, it) },
                recipe.tags.firstOrNull()
            )
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private val CARD_SHAPE = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
private const val CARD_RATIO = 0.86f

/** S32 : « Créer une collection avec ces N recettes » sous les étiquettes choisies (copie ponctuelle). */
@Composable
private fun CollectionFromTags(count: Int, onClick: () -> Unit) {
    Column {
        TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(pluralStringResource(R.plurals.collection_from_tags, count, count))
        }
        Text(
            stringResource(R.string.collection_from_tags_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}
