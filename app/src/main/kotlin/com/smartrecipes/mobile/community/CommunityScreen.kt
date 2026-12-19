package com.smartrecipes.mobile.community

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.HintCard
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionHeader
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.SearchFilters
import com.smartrecipes.shared.i18n.UiText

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
        ScreenHeader(
            title = stringResource(R.string.community_title),
            large = true,
            modifier = Modifier.padding(top = 12.dp)
        )
        // Explication masquable puis sélecteur pleine largeur (retour du propriétaire, 2026-12-14).
        HintCard(
            key = "community_intro",
            title = stringResource(R.string.community_hint_title),
            text = stringResource(R.string.community_hint_text),
            points = listOf(
                stringResource(R.string.community_hint_search),
                stringResource(R.string.community_hint_discover),
                stringResource(R.string.community_hint_verified),
                stringResource(R.string.community_hint_publish)
            ),
            modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, bottom = 12.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScreenPadding)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)
        ) {
            TabSegment(
                stringResource(R.string.search),
                tab == CommunityTab.SEARCH,
                modifier = Modifier.weight(1f)
            ) { viewModel.selectTab(CommunityTab.SEARCH) }
            TabSegment(
                stringResource(R.string.community_discover),
                tab == CommunityTab.DISCOVER,
                modifier = Modifier.weight(1f)
            ) { viewModel.selectTab(CommunityTab.DISCOVER) }
        }
        when (tab) {
            CommunityTab.SEARCH -> SearchPane(viewModel, onOpenRecipe)
            CommunityTab.DISCOVER -> DiscoverPane(viewModel, onOpenRecipe, onOpenReview)
        }
    }
}

@Composable
private fun TabSegment(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (selected) colors.primary else colors.surfaceContainer, label = "tab")
    val content by animateColorAsState(if (selected) colors.onPrimary else colors.onSurfaceVariant, label = "tabText")
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        contentColor = content,
        modifier = modifier
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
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
            placeholder = { Text(stringResource(R.string.community_search_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setQuery("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear))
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
                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.remove)) }
                )
            }
        }
        item {
            FilterChip(
                selected = filters.maxMinutes != null,
                onClick = { viewModel.setMaxMinutes(if (filters.maxMinutes == null) QUICK_MINUTES else null) },
                label = { Text(stringResource(R.string.community_filter_quick)) }
            )
        }
        item {
            FilterChip(
                selected = filters.difficulty == "EASY",
                onClick = { viewModel.setDifficulty(if (filters.difficulty == "EASY") null else "EASY") },
                label = { Text(stringResource(R.string.difficulty_easy)) }
            )
        }
        item {
            FilterChip(
                selected = filters.minStars != null,
                onClick = { viewModel.setMinStars(if (filters.minStars == null) GOOD_STARS else null) },
                label = { Text(stringResource(R.string.community_filter_rating)) }
            )
        }
        item {
            FilterChip(
                selected = filters.includeUnverified,
                onClick = { viewModel.setIncludeUnverified(!filters.includeUnverified) },
                label = { Text(stringResource(R.string.community_filter_unverified)) }
            )
        }
        if (!filters.isEmpty) {
            item { TextButton(onClick = viewModel::clearFilters) { Text(stringResource(R.string.clear)) } }
        }
    }
}

@Composable
private fun ResultsList(results: List<CommunityCard>, loading: Boolean, onOpenRecipe: (String) -> Unit) {
    if (results.isEmpty() && !loading) {
        EmptyState(
            icon = Icons.Rounded.Search,
            title = stringResource(R.string.community_empty_search),
            message = stringResource(R.string.community_empty_search_detail),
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
            title = stringResource(R.string.community_starting),
            message = stringResource(R.string.community_starting_detail),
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
                action = { TextButton(onClick = { onShowAll(row.tag) }) { Text(stringResource(R.string.see_all)) } }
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
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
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
                    stringResource(R.string.community_for_you) to feed.forYou,
                    stringResource(R.string.community_popular_today) to feed.popularToday,
                    stringResource(R.string.community_this_week) to feed.popularWeek,
                    stringResource(R.string.community_newest) to feed.newest
                ).filter { it.second.isNotEmpty() }
                LazyColumn(
                    contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    // Deux parties bien séparées : aider (vérifier des recettes), puis découvrir.
                    val me = state.me
                    if (me != null && me.canReview && me.pendingReviews > 0) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionHeader(
                                    stringResource(R.string.community_section_help),
                                    modifier = Modifier.padding(horizontal = ScreenPadding)
                                )
                                ReviewInvite(me.pendingReviews, onOpenReview)
                            }
                        }
                        if (sections.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = ScreenPadding)
                                    )
                                    SectionHeader(
                                        stringResource(R.string.community_section_recipes),
                                        modifier = Modifier.padding(horizontal = ScreenPadding)
                                    )
                                }
                            }
                        }
                    }
                    items(sections, key = { it.first }) { (title, cards) -> CardsSection(title, cards, onOpenRecipe) }
                    if (sections.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Outlined.Groups,
                                title = stringResource(R.string.community_discover_empty),
                                message = stringResource(R.string.community_discover_empty_detail),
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
        shape = RoundedCornerShape(22.dp),
        color = colors.primary,
        contentColor = colors.onPrimary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.AutoMirrored.Rounded.FactCheck, contentDescription = null, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.review_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.review_banner, pending), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
fun ErrorState(message: UiText, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            message.asString(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}
