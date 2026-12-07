package com.smartrecipes.mobile.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.shared.domain.suggestion.CookAgainReason
import com.smartrecipes.shared.domain.suggestion.CookAgainSuggestion

/**
 * « Ce soir ? » en tête de la bibliothèque : recettes à refaire et recettes jamais cuisinées
 * ([com.smartrecipes.shared.domain.suggestion.CookAgain]), en une rangée qui défile.
 */
@Composable
fun CookAgainRow(
    suggestions: List<CookAgainSuggestion>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxWidth().testTag(LibraryTestTags.COOK_AGAIN),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(R.string.cook_again_title), style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 8.dp)) {
            items(suggestions, key = { it.recipe.id.toString() }) { suggestion ->
                SuggestionCard(suggestion, onClick = { onOpen(suggestion.recipe.id.toString()) })
            }
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: CookAgainSuggestion, onClick: () -> Unit) {
    val recipe = suggestion.recipe
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.width(CARD_WIDTH)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RecipeThumb(
                seed = recipe.id.toString(),
                modifier = Modifier.fillMaxWidth().height(96.dp),
                iconSize = 32.dp,
                cornerRadius = 16.dp,
                imagePath = recipe.thumbPath ?: recipe.imagePath
            )
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                Text(
                    recipe.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    reasonText(suggestion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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

private val CARD_WIDTH = 150.dp
private const val DAYS_IN_WEEK = 7L
private const val DAYS_IN_MONTH = 30L
