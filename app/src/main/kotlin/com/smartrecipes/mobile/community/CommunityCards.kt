package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.shared.domain.community.CommunityCard
import java.util.Locale

/** « ★ 4,5 (12) », vide sans note. */
fun starsLabel(average: Double?, count: Int): String =
    average?.takeIf { count > 0 }?.let { "★ ${"%.1f".format(Locale.getDefault(), it)} ($count)" }.orEmpty()

@Composable
fun authorLabel(pseudo: String?, mine: Boolean = false): String = when {
    mine -> stringResource(R.string.community_by_you)
    pseudo != null -> stringResource(R.string.community_by, "@$pseudo")
    else -> stringResource(R.string.community_author_deleted)
}

/** Petite pastille (Officielle, Vérifiée, Non vérifiée). */
@Composable
fun CommunityBadge(text: String, background: Color, content: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = content,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
fun VerifiedBadge(verified: Boolean) {
    val colors = MaterialTheme.colorScheme
    if (verified) {
        CommunityBadge(
            stringResource(R.string.community_badge_verified),
            colors.secondaryContainer,
            colors.onSecondaryContainer
        )
    } else {
        CommunityBadge(
            stringResource(R.string.community_badge_unverified),
            colors.surfaceContainerHigh,
            colors.onSurfaceVariant
        )
    }
}

/** Carte d'un plat dans une rangée horizontale (catégories, Découvrir). */
@Composable
fun CommunityTile(card: CommunityCard, onClick: () -> Unit, width: Dp = 168.dp) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.width(width)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RecipeThumb(
                seed = card.familyId.toString(),
                imagePath = communityImage(card.thumbPath ?: card.imagePath),
                iconSize = 34.dp,
                cornerRadius = 16.dp,
                modifier = Modifier.fillMaxWidth().aspectRatio(1.15f)
            )
            Text(
                card.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(starsLabel(card.ratingAvg, card.ratingCount), variantsLabel(card.variantCount))
                    .filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1
            )
            if (!card.verified) VerifiedBadge(false)
        }
    }
}

/** Ligne de résultat de recherche. */
@Composable
fun CommunityResultRow(card: CommunityCard, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, color = Color.Transparent, modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 6.dp)
        ) {
            RecipeThumb(
                seed = card.familyId.toString(),
                imagePath = communityImage(card.thumbPath ?: card.imagePath),
                iconSize = 26.dp,
                cornerRadius = 14.dp,
                modifier = Modifier.size(72.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    card.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(
                    authorLabel(card.authorPseudo),
                    starsLabel(card.ratingAvg, card.ratingCount),
                    card.totalTimeMin?.let { formatDuration(it) }.orEmpty()
                ).filter { it.isNotEmpty() }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VerifiedBadge(card.verified)
                    if (card.variantCount > 1) {
                        Text(
                            variantsLabel(card.variantCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun variantsLabel(count: Int): String =
    if (count > 1) pluralStringResource(R.plurals.community_variants, count, count) else ""
