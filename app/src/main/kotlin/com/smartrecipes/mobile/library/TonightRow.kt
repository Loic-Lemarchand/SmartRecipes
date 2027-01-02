package com.smartrecipes.mobile.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.GlassPill
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.springyClickable
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.suggestion.CookAgainReason
import com.smartrecipes.shared.domain.suggestion.CookAgainSuggestion

/**
 * « Ce soir ? » en tête de la bibliothèque, en une rangée qui défile : le choix de l'IA du jour dans la
 * bibliothèque et la Communauté ([TonightIdeas]), sinon les règles seules.
 */
@Composable
fun TonightRow(
    ideas: List<TonightIdea>,
    onOpen: (String) -> Unit,
    onOpenCommunity: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Encadré teinté (retour du propriétaire, 2026-12-14) : « Ce soir ? » se détache nettement de la
    // bibliothèque qui suit, sous son propre titre « Toutes mes recettes ».
    val brand = SmartRecipesTheme.brand
    val byAi = ideas.any { it.reason != null }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(brand.glowStart, brand.glowEnd)))
            .padding(top = 16.dp, bottom = 14.dp)
            .testTag(LibraryTestTags.COOK_AGAIN),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.cook_again_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(if (byAi) R.string.tonight_by_ai else R.string.cook_again_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(ideas, key = { it.key }) { idea ->
                val suggestion = idea.suggestion
                val dish = idea.dish
                if (suggestion != null) {
                    val recipe = suggestion.recipe
                    IdeaCard(
                        seed = recipe.id.toString(),
                        title = recipe.title,
                        imagePath = recipe.thumbPath ?: recipe.imagePath,
                        pill = reasonText(suggestion),
                        reason = idea.reason,
                        onClick = { onOpen(recipe.id.toString()) }
                    )
                } else if (dish != null) {
                    IdeaCard(
                        seed = dish.variantId,
                        title = dish.title,
                        imagePath = communityImage(dish.imagePath),
                        pill = stringResource(R.string.community_title),
                        reason = idea.reason,
                        onClick = { onOpenCommunity(dish.variantId) }
                    )
                }
            }
        }
    }
}

/** Carte « Ce soir ? » (refonte 2026-12-13) : photo large, habitude ou origine en pastille, titre, raison de l'IA. */
@Composable
private fun IdeaCard(
    seed: String,
    title: String,
    imagePath: String?,
    pill: String,
    reason: String?,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(CARD_WIDTH)
            .springyClickable(RoundedCornerShape(20.dp), onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(CARD_IMAGE_HEIGHT)) {
            RecipeThumb(
                seed = seed,
                modifier = Modifier.fillMaxSize(),
                iconSize = 36.dp,
                cornerRadius = 20.dp,
                imagePath = imagePath
            )
            GlassPill(pill, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        if (!reason.isNullOrBlank()) {
            Text(
                reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun reasonText(suggestion: CookAgainSuggestion): String {
    val days = suggestion.daysSinceCooked
    val since = when {
        days == null -> null
        days < DAYS_IN_MONTH -> (days / DAYS_IN_WEEK).toInt().let {
            pluralStringResource(R.plurals.cook_again_weeks, it, it)
        }
        else -> (days / DAYS_IN_MONTH).toInt().let { pluralStringResource(R.plurals.cook_again_months, it, it) }
    }
    return when (suggestion.reason) {
        CookAgainReason.NEVER_COOKED -> stringResource(R.string.cook_again_never)
        CookAgainReason.FAVORITE -> since?.let { stringResource(R.string.cook_again_favorite_since, it) }
            ?: stringResource(R.string.cook_again_favorite)
        CookAgainReason.LIKED, CookAgainReason.AGAIN -> since ?: stringResource(R.string.cook_again_already)
    }
}

private val CARD_WIDTH = 196.dp
private val CARD_IMAGE_HEIGHT = 128.dp
private const val DAYS_IN_WEEK = 7L
private const val DAYS_IN_MONTH = 30L
