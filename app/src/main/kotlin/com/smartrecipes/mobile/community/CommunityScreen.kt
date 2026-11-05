package com.smartrecipes.mobile.community

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.SearchFilters

private const val QUICK_MINUTES = 30
private const val GOOD_STARS = 4.0

/** Onglet Communauté (community.md §4) : Rechercher et Découvrir. */
@Composable
fun CommunityScreen(
    onOpenRecipe: (String) -> Unit,
    onOpenReview: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CommunityViewModel = hiltViewModel()
) {
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        ScreenHeader(title = "Communauté", large = true, modifier = Modifier.padding(top = 12.dp))
        Row(
            modifier = Modifier
                .padding(horizontal = ScreenPadding)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)
        ) {
            TabSegment("Rechercher", tab == CommunityTab.SEARCH) { viewModel.selectTab(CommunityTab.SEARCH) }
            TabSegment("Découvrir", tab == CommunityTab.DISCOVER) { viewModel.selectTab(CommunityTab.DISCOVER) }
        }
        when (tab) {
            CommunityTab.SEARCH -> SearchPane(viewModel, onOpenRecipe)
            CommunityTab.DISCOVER -> DiscoverPane(viewModel, onOpenRecipe, onOpenReview)
        }
    }
}

@Composable
private fun TabSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.surfaceContainerLowest else colors.surfaceContainer,
        contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant,
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun SearchPane(viewModel: CommunityViewModel, onOpenRecipe: (String) -> Unit) {
    val state by viewModel.search.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val filters = state.filters
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text("Titre, ingrédient, étiquette…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setQuery("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Effacer la recherche")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp)
        )
        FilterRow(filters, viewModel)
        Box(Modifier.fillMaxSize()) {
            when {
                state.error != null -> ErrorState(state.error!!, onRetry = viewModel::refresh)
                state.results != null && !filters.isEmpty -> ResultsList(state.results!!, state.loading, onOpenRecipe)
                state.categories != null && filters.isEmpty ->
                    CategoriesList(state.categories!!, onOpenRecipe, onShowAll = viewModel::setTag)
                else -> Unit
            }
            if (state.loading) {
                AiSpinner(size = 36.dp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp))
            }
        }
    }
}

@Composable
private fun FilterRow(filters: SearchFilters, viewModel: CommunityViewModel) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        filters.tag?.let { tag ->
            item {
                FilterChip(
                    selected = true,
                    onClick = { viewModel.setTag(null) },
                    label = { Text(tag.replaceFirstChar { it.uppercase() }) },
                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Retirer") }
                )
            }
        }
        item {
            FilterChip(
                selected = filters.maxMinutes != null,
                onClick = { viewModel.setMaxMinutes(if (filters.maxMinutes == null) QUICK_MINUTES else null) },
                label = { Text("30 min max") }
            )
        }
        item {
            FilterChip(
                selected = filters.difficulty == "EASY",
                onClick = { viewModel.setDifficulty(if (filters.difficulty == "EASY") null else "EASY") },
                label = { Text("Facile") }
            )
        }
        item {
            FilterChip(
                selected = filters.minStars != null,
                onClick = { viewModel.setMinStars(if (filters.minStars == null) GOOD_STARS else null) },
                label = { Text("★ 4 et plus") }
            )
        }
        item {
            FilterChip(
                selected = filters.includeUnverified,
                onClick = { viewModel.setIncludeUnverified(!filters.includeUnverified) },
                label = { Text("Non vérifiées") }
            )
        }
        if (!filters.isEmpty) {
            item { TextButton(onClick = viewModel::clearFilters) { Text("Effacer") } }
        }
    }
}

@Composable
private fun ResultsList(results: List<CommunityCard>, loading: Boolean, onOpenRecipe: (String) -> Unit) {
    if (results.isEmpty() && !loading) {
        EmptyState(
            icon = Icons.Rounded.Search,
            title = "Aucune recette",
            message = "Essayez d’autres mots, retirez un filtre ou ajoutez « Non vérifiées ».",
            modifier = Modifier.padding(top = 24.dp)
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp)) {
        items(results, key = { it.familyId.toString() }) { card ->
            CommunityResultRow(card, onClick = { onOpenRecipe(card.variantId.toString()) })
        }
    }
}

@Composable
private fun CategoriesList(
    rows: List<com.smartrecipes.shared.domain.community.CategoryRow>,
    onOpenRecipe: (String) -> Unit,
    onShowAll: (String) -> Unit
) {
    if (rows.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.Groups,
            title = "La communauté démarre",
            message = "Aucune recette vérifiée pour l’instant. Publiez une de vos recettes depuis sa fiche, " +
                "ou activez « Non vérifiées ».",
            modifier = Modifier.padding(top = 24.dp)
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(rows, key = { it.key }) { row ->
            CardsSection(
                title = row.label,
                cards = row.cards,
                onOpenRecipe = onOpenRecipe,
                action = { TextButton(onClick = { onShowAll(row.tag) }) { Text("Tout voir") } }
            )
        }
    }
}

@Composable
private fun CardsSection(
    title: String,
    cards: List<CommunityCard>,
    onOpenRecipe: (String) -> Unit,
    action: @Composable () -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            action()
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(cards, key = { it.familyId.toString() }) { card ->
                CommunityTile(card, onClick = { onOpenRecipe(card.variantId.toString()) })
            }
        }
    }
}

@Composable
private fun DiscoverPane(viewModel: CommunityViewModel, onOpenRecipe: (String) -> Unit, onOpenReview: () -> Unit) {
    val state by viewModel.discover.collectAsStateWithLifecycle()
    val feed = state.feed
    Box(Modifier.fillMaxSize()) {
        when {
            state.error != null -> ErrorState(state.error!!, onRetry = viewModel::refresh)
            feed != null -> {
                val sections = listOf(
                    "Pour vous" to feed.forYou,
                    "Populaires aujourd’hui" to feed.popularToday,
                    "Cette semaine" to feed.popularWeek,
                    "Nouvelles recettes vérifiées" to feed.newest
                ).filter { it.second.isNotEmpty() }
                LazyColumn(
                    contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    val me = state.me
                    if (me != null && me.canReview && me.pendingReviews > 0) {
                        item { ReviewInvite(me.pendingReviews, onOpenReview) }
                    }
                    items(sections, key = { it.first }) { (title, cards) -> CardsSection(title, cards, onOpenRecipe) }
                    if (sections.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Outlined.Groups,
                                title = "Rien à découvrir pour l’instant",
                                message = "Les recettes vérifiées, populaires et choisies pour vous apparaîtront ici.",
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                    }
                }
            }
            else -> Unit
        }
        if (state.loading) AiSpinner(size = 36.dp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp))
    }
}

@Composable
private fun ReviewInvite(pending: Int, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        color = colors.primaryContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.AutoMirrored.Rounded.FactCheck, contentDescription = null, tint = colors.onPrimaryContainer)
            Column(Modifier.weight(1f)) {
                Text("À vérifier", style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer)
                Text(
                    "Aidez à vérifier 3 recettes · $pending en attente",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onRetry) { Text("Réessayer") }
    }
}
