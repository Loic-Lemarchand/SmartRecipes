package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.HintCard
import com.smartrecipes.mobile.ui.components.RecipePickerSheet
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionHeader
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.mobile.ui.components.springyClickable
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.SearchFilters
import com.smartrecipes.shared.i18n.UiText
import java.util.UUID

private const val QUICK_MINUTES = 30
private const val GOOD_STARS = 4.0
private const val GRID_COLUMNS = 2

/** Régimes proposés en filtre : étiquettes du vocabulaire commun (catégories du serveur). */
private val DIETS = listOf(
    "végétarien" to R.string.community_diet_vegetarian,
    "végan" to R.string.community_diet_vegan,
    "sans gluten" to R.string.community_diet_gluten_free
)

/** Tri des résultats, fait sur le téléphone (30 résultats au plus). */
private enum class ResultSort(val label: Int) {
    RELEVANCE(R.string.community_sort_relevance),
    RATING(R.string.community_sort_rating),
    QUICK(R.string.community_sort_quick)
}

private fun List<CommunityCard>.sortedFor(sort: ResultSort): List<CommunityCard> = when (sort) {
    ResultSort.RELEVANCE -> this
    ResultSort.RATING -> sortedWith(
        compareByDescending<CommunityCard> { it.ratingAvg?.takeIf { _ -> it.ratingCount > 0 } ?: 0.0 }
            .thenByDescending { it.ratingCount }
    )
    ResultSort.QUICK -> sortedBy { it.totalTimeMin ?: Int.MAX_VALUE }
}

/**
 * Onglet Communauté (community.md §4). Refonte du 2026-12-19 : un seul fil, comme la bibliothèque.
 * En haut la recherche et ses filtres ; sans recherche, « À vérifier », « Pour vous » en grandes cartes,
 * les sélections du moment puis les catégories ; avec une recherche ou un filtre, une grille de résultats.
 */
@Composable
fun CommunityScreen(
    onOpenRecipe: (String) -> Unit,
    onOpenReview: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenOwnRecipe: (String) -> Unit = {},
    viewModel: CommunityViewModel = hiltViewModel()
) {
    val search by viewModel.search.collectAsStateWithLifecycle()
    val discover by viewModel.discover.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val brand = SmartRecipesTheme.brand
    val open: (CommunityCard) -> Unit = { onOpenRecipe(it.variantId.toString()) }
    var sort by rememberSaveable { mutableStateOf(ResultSort.RELEVANCE) }
    var picking by rememberSaveable { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        // Halo doux derrière l'en-tête, comme l'accueil de la bibliothèque.
        Box(
            Modifier
                .fillMaxWidth()
                .height(GLOW_HEIGHT)
                .background(Brush.verticalGradient(listOf(brand.glowStart, MaterialTheme.colorScheme.background)))
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(bottom = BOTTOM_SPACE)
        ) {
            item(key = "header") {
                ScreenHeader(
                    title = stringResource(R.string.community_title),
                    subtitle = stringResource(R.string.community_tagline),
                    large = true,
                    modifier = Modifier.padding(top = 12.dp)
                ) { PublishButton(onClick = { picking = true }) }
            }
            item(key = "search") {
                SearchField(
                    query = query,
                    onQuery = viewModel::setQuery,
                    modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
                )
            }
            item(key = "filters") { FilterRow(search.filters, viewModel) }
            if (search.filters.isEmpty) {
                browseItems(
                    discover = discover,
                    categories = search.categories,
                    categoriesError = search.error,
                    onOpen = open,
                    onOpenReview = onOpenReview,
                    onTag = viewModel::setTag,
                    onRetry = viewModel::refresh
                )
            } else {
                resultsItems(
                    search = search,
                    sort = sort,
                    onSort = { sort = it },
                    onOpen = open,
                    onRetry = viewModel::refresh,
                    onClear = viewModel::clearFilters,
                    onIncludeUnverified = { viewModel.setIncludeUnverified(true) }
                )
            }
        }
    }
    if (picking) {
        val mine by viewModel.myRecipes.collectAsStateWithLifecycle()
        RecipePickerSheet(
            title = stringResource(R.string.community_publish_pick),
            recipes = mine,
            selected = emptySet(),
            onToggle = { recipe ->
                picking = false
                onOpenOwnRecipe(recipe.id.toString())
            },
            onDismiss = { picking = false }
        )
    }
}

/** « Publier » en pilule safran : choisir une de ses recettes, dont la fiche porte la carte Communauté. */
@Composable
private fun PublishButton(onClick: () -> Unit) {
    val brand = SmartRecipesTheme.brand
    val shape = CircleShape
    Row(
        modifier = Modifier
            .springyClickable(
                shape,
                onClick = onClick,
                onClickLabel = stringResource(R.string.community_publish_recipe)
            )
            .background(brand.accent, shape)
            .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, tint = brand.onAccent, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.publish), style = MaterialTheme.typography.labelLarge, color = brand.onAccent)
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = onQuery,
        modifier = modifier.fillMaxWidth().border(1.dp, colors.outlineVariant, CircleShape),
        placeholder = { Text(stringResource(R.string.community_search_placeholder)) },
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
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerLowest,
            unfocusedContainerColor = colors.surfaceContainerLowest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            unfocusedLeadingIconColor = colors.onSurfaceVariant,
            focusedLeadingIconColor = colors.onSurfaceVariant
        )
    )
}

@Composable
private fun FilterRow(filters: SearchFilters, viewModel: CommunityViewModel) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        filters.tag?.takeIf { it !in DIETS.map { d -> d.first } }?.let { tag ->
            item(key = "tag") {
                Pill(
                    label = tag.replaceFirstChar { it.uppercase() },
                    selected = true,
                    onClick = { viewModel.setTag(null) },
                    trailing = {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.remove),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }
        items(DIETS, key = { it.first }) { (tag, label) ->
            Pill(stringResource(label), filters.tag == tag) {
                viewModel.setTag(if (filters.tag == tag) null else tag)
            }
        }
        item(key = "quick") {
            Pill(stringResource(R.string.community_filter_quick), filters.maxMinutes != null) {
                viewModel.setMaxMinutes(if (filters.maxMinutes == null) QUICK_MINUTES else null)
            }
        }
        item(key = "easy") {
            Pill(stringResource(R.string.difficulty_easy), filters.difficulty == "EASY") {
                viewModel.setDifficulty(if (filters.difficulty == "EASY") null else "EASY")
            }
        }
        item(key = "stars") {
            Pill(stringResource(R.string.community_filter_rating), filters.minStars != null) {
                viewModel.setMinStars(if (filters.minStars == null) GOOD_STARS else null)
            }
        }
        item(key = "unverified") {
            Pill(stringResource(R.string.community_filter_unverified), filters.includeUnverified) {
                viewModel.setIncludeUnverified(!filters.includeUnverified)
            }
        }
    }
}

/** Filtre en pilule, plein en basilic quand il est actif (même dessin que la bibliothèque). */
@Composable
private fun Pill(label: String, selected: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        trailingIcon = trailing,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.height(36.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceContainerLowest,
            selectedContainerColor = colors.primary,
            selectedLabelColor = colors.onPrimary,
            selectedTrailingIconColor = colors.onPrimary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = colors.outlineVariant,
            selectedBorderColor = Color.Transparent
        )
    )
}

private fun CommunityPicks?.cards(row: CommunityPicks.() -> List<CommunityIdea>): List<CommunityCard> =
    this?.row().orEmpty().map { it.card }.distinctBy { it.familyId }

/** Sans recherche : aider, puis découvrir (sélections du moment), puis parcourir par catégorie. */
private fun LazyListScope.browseItems(
    discover: DiscoverUi,
    categories: List<CategoryRow>?,
    categoriesError: UiText?,
    onOpen: (CommunityCard) -> Unit,
    onOpenReview: () -> Unit,
    onTag: (String) -> Unit,
    onRetry: () -> Unit
) {
    item(key = "hint") {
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
            modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 12.dp)
        )
    }
    val me = discover.me
    if (me != null && me.canReview && me.pendingReviews > 0) {
        item(key = "review") {
            ReviewInvite(
                me.pendingReviews,
                onOpenReview,
                Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 16.dp)
            )
        }
    }
    val feed = discover.feed
    val picks = discover.picks
    val reasons = picks?.let { p -> (p.forYou + p.thisWeek).associate { it.card.familyId to it.reason } }.orEmpty()
    // Choisies par l'IA (CommunityIdeas), sinon la sélection du serveur.
    val forYouByAi = !picks?.forYou.isNullOrEmpty()
    val forYou = if (forYouByAi) picks.cards { forYou } else feed?.forYou.orEmpty()
    if (forYou.isNotEmpty()) {
        item(key = "for_you") {
            val detail = if (forYouByAi) R.string.community_for_you_ai else R.string.community_for_you_detail
            Section(stringResource(R.string.community_for_you), stringResource(detail)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(forYou, key = { it.familyId.toString() }) { card ->
                        CommunityHeroCard(card, onClick = { onOpen(card) }, reason = reasons[card.familyId])
                    }
                }
            }
        }
    }
    if (!categories.isNullOrEmpty()) {
        item(key = "category_chips") {
            Section(stringResource(R.string.community_browse)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(categories, key = { "chip_${it.key}" }) { row ->
                        Pill(row.label, selected = false, onClick = { onTag(row.tag) })
                    }
                }
            }
        }
    }
    // Une recette déjà montrée plus haut n'est pas répétée dans les sélections suivantes.
    val shown = forYou.map { it.familyId }.toMutableSet()
    val weekByAi = picks.cards { thisWeek }.filter { shown.add(it.familyId) }
    if (weekByAi.isNotEmpty()) {
        item(key = "pick_week_ai") {
            Section(stringResource(R.string.community_this_week), stringResource(R.string.community_this_week_ai)) {
                TileRow(weekByAi, onOpen, reasons)
            }
        }
    }
    if (feed != null) {
        listOfNotNull(
            "today" to (R.string.community_popular_today to feed.popularToday),
            ("week" to (R.string.community_this_week to feed.popularWeek)).takeIf { weekByAi.isEmpty() },
            "newest" to (R.string.community_newest to feed.newest)
        ).forEach { (key, pick) ->
            val cards = pick.second.filter { shown.add(it.familyId) }
            if (cards.isNotEmpty()) {
                item(key = "pick_$key") {
                    Section(stringResource(pick.first)) { TileRow(cards, onOpen) }
                }
            }
        }
    }
    categories?.forEach { row ->
        item(key = "category_${row.key}") {
            Section(
                title = row.label,
                action = { TextButton(onClick = { onTag(row.tag) }) { Text(stringResource(R.string.see_all)) } }
            ) { TileRow(row.cards, onOpen) }
        }
    }
    val loading = discover.loading || (categories == null && categoriesError == null)
    val error = discover.error ?: categoriesError
    val nothing = feed?.let {
        it.forYou.isEmpty() && it.popularToday.isEmpty() && it.popularWeek.isEmpty() && it.newest.isEmpty()
    } != false && categories.isNullOrEmpty()
    when {
        loading && nothing -> item(key = "loading") { LoadingRow() }
        error != null && nothing -> item(key = "error") { ErrorState(error, onRetry) }
        nothing -> item(key = "empty") {
            EmptyState(
                icon = Icons.Outlined.Groups,
                title = stringResource(R.string.community_starting),
                message = stringResource(R.string.community_starting_detail),
                modifier = Modifier.padding(top = 32.dp)
            )
        }
    }
}

/**
 * Avec une recherche ou un filtre : le nombre de recettes et le tri, puis une grille de deux colonnes.
 * Sans résultat vérifié, on propose tout de suite de chercher aussi parmi les non vérifiées.
 */
private fun LazyListScope.resultsItems(
    search: SearchUi,
    sort: ResultSort,
    onSort: (ResultSort) -> Unit,
    onOpen: (CommunityCard) -> Unit,
    onRetry: () -> Unit,
    onClear: () -> Unit,
    onIncludeUnverified: () -> Unit
) {
    val results = search.results?.sortedFor(sort)
    when {
        search.error != null -> item(key = "error") { ErrorState(search.error, onRetry) }
        results == null -> item(key = "loading") { LoadingRow() }
        results.isEmpty() && !search.loading -> item(key = "empty") {
            EmptyState(
                icon = Icons.Rounded.Search,
                title = stringResource(R.string.community_empty_search),
                message = stringResource(
                    if (search.filters.includeUnverified) {
                        R.string.community_empty_search_all
                    } else {
                        R.string.community_empty_search_detail
                    }
                ),
                modifier = Modifier.padding(top = 32.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!search.filters.includeUnverified) {
                        TextButton(onClick = onIncludeUnverified) {
                            Text(stringResource(R.string.community_search_unverified_too))
                        }
                    }
                    TextButton(onClick = onClear) { Text(stringResource(R.string.community_clear_filters)) }
                }
            }
        }
        else -> {
            item(key = "count") { ResultsHeader(results.size, search.loading, sort, onSort, onClear) }
            items(results.chunked(GRID_COLUMNS), key = { row -> row.first().familyId.toString() }) { row ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    row.forEach { card ->
                        CommunityTile(card, onClick = { onOpen(card) }, modifier = Modifier.weight(1f))
                    }
                    repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ResultsHeader(
    count: Int,
    loading: Boolean,
    sort: ResultSort,
    onSort: (ResultSort) -> Unit,
    onClear: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            pluralStringResource(R.plurals.recipes_count, count, count),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        if (loading) AiSpinner(size = 22.dp)
        Box {
            TextButton(onClick = { menu = true }) {
                Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(sort.label))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                ResultSort.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(option.label)) },
                        onClick = {
                            menu = false
                            onSort(option)
                        },
                        trailingIcon = {
                            if (option == sort) Icon(Icons.Rounded.Check, contentDescription = null)
                        }
                    )
                }
            }
        }
        TextButton(onClick = onClear) { Text(stringResource(R.string.clear)) }
    }
}

/** Partie du fil : titre en grand (et sous-titre), action à droite, puis son contenu. */
@Composable
private fun Section(
    title: String,
    subtitle: String? = null,
    action: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader(title, subtitle = subtitle, modifier = Modifier.weight(1f))
            action()
        }
        content()
    }
}

@Composable
private fun TileRow(
    cards: List<CommunityCard>,
    onOpen: (CommunityCard) -> Unit,
    reasons: Map<UUID, String> = emptyMap()
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(cards, key = { it.familyId.toString() }) { card ->
            CommunityTile(card, onClick = { onOpen(card) }, reason = reasons[card.familyId])
        }
    }
}

@Composable
private fun LoadingRow() {
    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
        AiSpinner(size = 40.dp)
    }
}

/** Invitation à vérifier : carte safran, bien distincte des recettes. */
@Composable
private fun ReviewInvite(pending: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val brand = SmartRecipesTheme.brand
    val shape = RoundedCornerShape(24.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.fillMaxWidth().springyClickable(shape, onClick = onOpen)
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).background(brand.accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.FactCheck, contentDescription = null, tint = brand.onAccent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.community_review_invite_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    pluralStringResource(R.plurals.community_review_invite, pending, pending),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
fun ErrorState(message: UiText, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(ScreenPadding).padding(top = 24.dp),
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

private val GLOW_HEIGHT = 320.dp
private val BOTTOM_SPACE = 104.dp
