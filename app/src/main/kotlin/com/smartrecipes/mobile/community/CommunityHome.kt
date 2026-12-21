package com.smartrecipes.mobile.community

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.GlassPill
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.mobile.ui.components.springyClickable
import com.smartrecipes.mobile.ui.components.tintFor
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import java.time.LocalDate
import java.time.temporal.IsoFields
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Page d'accueil de la Communauté réinventée (2026-12-21, demande du propriétaire : « une expérience plus
// intéressante »). Des rubriques de magazine au lieu de rangées identiques : à la une en grand, « Envie de… »,
// le hasard, le thème de la semaine, le podium, les nouveautés et les catégories en mosaïque.

/**
 * Envies proposées, chacune liée à une étiquette des catégories du serveur ; montrées seulement si
 * l'étiquette a des recettes.
 */
internal data class Mood(val emoji: String, val label: Int, val tag: String)

internal val MOODS = listOf(
    Mood("⚡", R.string.mood_quick, "rapide"),
    Mood("🍝", R.string.mood_pasta, "pâtes"),
    Mood("🥗", R.string.mood_veggie, "végétarien"),
    Mood("🍗", R.string.mood_chicken, "poulet"),
    Mood("🐟", R.string.mood_fish, "poisson"),
    Mood("🍜", R.string.mood_asian, "asiatique"),
    Mood("🧀", R.string.mood_cheese, "fromage"),
    Mood("🍹", R.string.mood_aperitif, "apéritif"),
    Mood("🥐", R.string.mood_breakfast, "petit-déjeuner"),
    Mood("🍰", R.string.mood_dessert, "dessert"),
    Mood("🍫", R.string.mood_chocolate, "chocolat")
)

/** Recettes « à la une » : les sélections du serveur, celles avec photo d'abord, sans doublon. */
internal fun featuredCards(pools: List<List<CommunityCard>>, count: Int = FEATURED_COUNT): List<CommunityCard> =
    pools.flatten()
        .distinctBy { it.familyId }
        .sortedByDescending { it.imagePath != null || it.thumbPath != null }
        .take(count)

/** Thème de la semaine : une catégorie fournie (au moins 2 recettes), qui change chaque lundi. */
internal fun weeklyTheme(categories: List<CategoryRow>, today: LocalDate = LocalDate.now()): CategoryRow? {
    val candidates = categories.filter { it.cards.size >= 2 }
    if (candidates.isEmpty()) return null
    val week = today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) + today.get(IsoFields.WEEK_BASED_YEAR)
    return candidates[week % candidates.size]
}

/** Grand carrousel « À la une » : une photo pleine largeur par page, qui défile seule toutes les 5 s. */
@Composable
internal fun FeaturedPager(cards: List<CommunityCard>, onOpen: (CommunityCard) -> Unit) {
    if (cards.isEmpty()) return
    val pager = rememberPagerState { cards.size }
    LaunchedEffect(pager, cards.size) {
        while (cards.size > 1) {
            delay(AUTO_SCROLL_MILLIS)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % cards.size)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            pageSpacing = 12.dp
        ) { page ->
            val card = cards[page]
            val distance = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue
            val scale = 1f - PAGE_SHRINK * distance.coerceAtMost(1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(FEATURED_HEIGHT)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .springyClickable(FEATURED_SHAPE, onClick = { onOpen(card) })
            ) {
                RecipeThumb(
                    seed = card.familyId.toString(),
                    imagePath = communityImage(card.imagePath ?: card.thumbPath),
                    iconSize = 72.dp,
                    cornerRadius = 28.dp,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.35f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.72f)
                            )
                        )
                )
                GlassPill(
                    stringResource(R.string.community_featured),
                    icon = Icons.Rounded.Star,
                    modifier = Modifier.align(Alignment.TopStart).padding(14.dp)
                )
                Column(
                    Modifier.align(Alignment.BottomStart).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        card.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOf(
                        authorLabel(card.authorPseudo),
                        starsLabel(card.ratingAvg, card.ratingCount),
                        card.totalTimeMin?.let { formatDuration(it) }.orEmpty()
                    ).filter { it.isNotEmpty() }.joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
                }
            }
        }
        if (cards.size > 1) PagerDots(count = cards.size, current = pager.currentPage)
    }
}

@Composable
private fun PagerDots(count: Int, current: Int) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        repeat(count) { index ->
            val colors = MaterialTheme.colorScheme
            val width by animateDpAsState(if (index == current) 20.dp else 6.dp, label = "dot")
            Box(
                Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(
                        if (index == current) colors.primary else colors.outlineVariant
                    )
            )
        }
    }
}

/** « Envie de… » : grosses tuiles colorées avec un emoji, qui lancent la recherche sur l'étiquette. */
@Composable
internal fun MoodStrip(moods: List<Mood>, onTag: (String) -> Unit) {
    if (moods.isEmpty()) return
    val tints = SmartRecipesTheme.brand.tints
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(moods, key = { _, mood -> mood.tag }) { index, mood ->
            val tint = tints[index % tints.size]
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier
                    .width(MOOD_WIDTH)
                    .springyClickable(shape, onClick = { onTag(mood.tag) })
                    .background(tint.background, shape)
                    .padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(mood.emoji, fontSize = 30.sp)
                Text(
                    stringResource(mood.label),
                    style = MaterialTheme.typography.labelMedium,
                    color = tint.content,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * « Pas d'idée ? » : le dé fait défiler quelques titres puis s'arrête sur une recette au hasard,
 * qu'on ouvre ou qu'on relance.
 */
@Composable
internal fun SurpriseCard(pool: List<CommunityCard>, onOpen: (CommunityCard) -> Unit, modifier: Modifier = Modifier) {
    if (pool.isEmpty()) return
    val brand = SmartRecipesTheme.brand
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf<CommunityCard?>(null) }
    var rolling by remember { mutableStateOf(false) }
    val roll: () -> Unit = {
        if (!rolling) {
            rolling = true
            scope.launch {
                repeat(ROLL_STEPS) { step ->
                    shown = pool.random()
                    delay(ROLL_FIRST_MILLIS + step * ROLL_SLOWDOWN_MILLIS)
                }
                shown = pool.filter { it.familyId != shown?.familyId }.randomOrNull() ?: pool.random()
                rolling = false
            }
        }
    }
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(brand.glowEnd, brand.glowStart)))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(48.dp).background(brand.accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Casino, contentDescription = null, tint = brand.onAccent)
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.surprise_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.surprise_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        AnimatedContent(
            targetState = shown,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "surprise"
        ) { card ->
            if (card == null) {
                PillButton(stringResource(R.string.surprise_roll), Icons.Rounded.Casino, onClick = roll)
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .springyClickable(RoundedCornerShape(20.dp), onClick = { if (!rolling) onOpen(card) })
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RecipeThumb(
                        seed = card.familyId.toString(),
                        imagePath = communityImage(card.thumbPath ?: card.imagePath),
                        iconSize = 26.dp,
                        cornerRadius = 14.dp,
                        modifier = Modifier.size(64.dp)
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            card.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            authorLabel(card.authorPseudo),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!rolling) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.surprise_again),
                            modifier = Modifier
                                .clip(CircleShape)
                                .springyClickable(CircleShape, onClick = roll)
                                .padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Thème de la semaine : bandeau teinté avec son nom en grand, puis ses recettes. */
@Composable
internal fun WeeklyThemeSection(
    theme: CategoryRow,
    onOpen: (CommunityCard) -> Unit,
    onTag: (String) -> Unit
) {
    val tint = tintFor(theme.key)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier
                .padding(horizontal = ScreenPadding)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(tint.background)
                .springyClickable(RoundedCornerShape(24.dp), onClick = { onTag(theme.tag) })
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.community_weekly_theme).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = tint.content
                )
                Text(theme.label, style = MaterialTheme.typography.headlineMedium, color = tint.content)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = tint.content)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(theme.cards, key = { it.familyId.toString() }) { card ->
                CommunityTile(card, onClick = { onOpen(card) })
            }
        }
    }
}

/** Le podium : trois recettes du moment avec un grand numéro. */
@Composable
internal fun TopRanking(cards: List<CommunityCard>, onOpen: (CommunityCard) -> Unit) {
    Column(
        Modifier.padding(horizontal = ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cards.forEachIndexed { index, card ->
            val shape = RoundedCornerShape(22.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .springyClickable(shape, onClick = { onOpen(card) })
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.displaySmall,
                    color = if (index == 0) SmartRecipesTheme.brand.accent else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.widthIn(min = 36.dp).padding(start = 6.dp)
                )
                RecipeThumb(
                    seed = card.familyId.toString(),
                    imagePath = communityImage(card.thumbPath ?: card.imagePath),
                    iconSize = 26.dp,
                    cornerRadius = 16.dp,
                    modifier = Modifier.size(68.dp)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        card.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOf(
                        starsLabel(card.ratingAvg, card.ratingCount),
                        card.totalTimeMin?.let { formatDuration(it) }.orEmpty(),
                        authorLabel(card.authorPseudo)
                    ).filter { it.isNotEmpty() }.joinToString(" · ")
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Une ligne de la mosaïque des catégories : deux tuiles photo avec leur nom posé dessus. */
@Composable
internal fun CategoryTilesRow(row: List<CategoryRow>, onTag: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        row.forEach { category ->
            val cover = category.cards.firstOrNull { it.thumbPath != null || it.imagePath != null }
                ?: category.cards.first()
            val shape = RoundedCornerShape(20.dp)
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(CATEGORY_RATIO)
                    .springyClickable(shape, onClick = { onTag(category.tag) })
            ) {
                RecipeThumb(
                    seed = category.key,
                    imagePath = communityImage(cover.thumbPath ?: cover.imagePath),
                    iconSize = 30.dp,
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                )
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    Text(
                        category.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1
                    )
                    val count = category.cards.size
                    Text(
                        pluralStringResource(R.plurals.recipes_count, count, count),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
        repeat(CATEGORY_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Invitation finale : partager sa recette fétiche. */
@Composable
internal fun ShareInvite(onPublish: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(colors.primaryContainer)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("👩‍🍳", fontSize = 34.sp)
        Text(
            stringResource(R.string.community_share_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onPrimaryContainer
        )
        Text(
            stringResource(R.string.community_share_detail),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onPrimaryContainer
        )
        PillButton(stringResource(R.string.community_publish_recipe), Icons.Rounded.Add, onClick = onPublish)
    }
}

/** Bouton pilule safran (icône + texte), utilisé par le dé et « Publier ». */
@Composable
internal fun PillButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    val brand = SmartRecipesTheme.brand
    Row(
        Modifier
            .springyClickable(CircleShape, onClick = onClick)
            .background(brand.accent, CircleShape)
            .padding(start = 14.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = brand.onAccent, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = brand.onAccent)
    }
}

internal const val CATEGORY_COLUMNS = 2
private const val FEATURED_COUNT = 5
private const val AUTO_SCROLL_MILLIS = 5_000L
private const val PAGE_SHRINK = 0.06f
private val FEATURED_HEIGHT = 380.dp
private val FEATURED_SHAPE = RoundedCornerShape(28.dp)
private val MOOD_WIDTH = 84.dp
private const val CATEGORY_RATIO = 1.5f
private const val ROLL_STEPS = 9
private const val ROLL_FIRST_MILLIS = 50L
private const val ROLL_SLOWDOWN_MILLIS = 25L
