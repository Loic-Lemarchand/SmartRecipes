package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.GlassPill
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.mobile.ui.components.springyClickable
import com.smartrecipes.shared.domain.community.CommunityCard
import java.util.Locale

// Refonte de la Communauté (2026-12-19) : mêmes cartes photo que la bibliothèque (pastilles « verre »
// posées sur la photo, enfoncement au toucher), une grande carte « à la une » pour « Pour vous ».

/** « ★ 4,5 (12) », vide sans note. */
fun starsLabel(average: Double?, count: Int): String =
    average?.takeIf { count > 0 }?.let { "★ ${ratingValue(it)} ($count)" }.orEmpty()

/** « 4,5 » : moyenne arrondie au dixième, dans la langue du téléphone. */
fun ratingValue(average: Double): String = "%.1f".format(Locale.getDefault(), average)

@Composable
fun authorLabel(pseudo: String?, mine: Boolean = false): String = when {
    mine -> stringResource(R.string.community_by_you)
    pseudo != null -> stringResource(R.string.community_by, "@$pseudo")
    else -> stringResource(R.string.community_author_deleted)
}

/** Petite pastille arrondie (Officielle, Vérifiée, Non vérifiée, statut). */
@Composable
fun CommunityBadge(text: String, background: Color, content: Color, icon: ImageVector? = null) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .padding(start = if (icon != null) 6.dp else 10.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = content, modifier = Modifier.size(14.dp)) }
        Text(text, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

@Composable
fun VerifiedBadge(verified: Boolean) {
    val colors = MaterialTheme.colorScheme
    if (verified) {
        CommunityBadge(
            stringResource(R.string.community_badge_verified),
            colors.primaryContainer,
            colors.onPrimaryContainer,
            icon = Icons.Rounded.Verified
        )
    } else {
        CommunityBadge(
            stringResource(R.string.community_badge_unverified),
            colors.surfaceContainerHigh,
            colors.onSurfaceVariant
        )
    }
}

@Composable
fun OfficialBadge() {
    val colors = MaterialTheme.colorScheme
    CommunityBadge(stringResource(R.string.public_official), colors.secondaryContainer, colors.onSecondaryContainer)
}

/**
 * Carte d'un plat (rangées horizontales et grille de résultats) : photo au format portrait avec la note
 * et la durée en pastilles, titre, puis l'auteur. Sans [modifier] de largeur, elle fait [width].
 */
@Composable
fun CommunityTile(
    card: CommunityCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(TILE_WIDTH),
    reason: String? = null
) {
    Column(
        modifier = modifier.springyClickable(TILE_SHAPE, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(TILE_RATIO)) {
            RecipeThumb(
                seed = card.familyId.toString(),
                imagePath = communityImage(card.thumbPath ?: card.imagePath),
                iconSize = 40.dp,
                cornerRadius = 22.dp,
                modifier = Modifier.fillMaxSize()
            )
            PhotoPills(card, Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Column(
            Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                card.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val colors = MaterialTheme.colorScheme
            Text(
                cardMeta(card),
                style = MaterialTheme.typography.bodySmall,
                color = if (card.verified) colors.onSurfaceVariant else colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!reason.isNullOrBlank()) {
                Text(
                    reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Grande carte « à la une » : la photo entière, titre et auteur posés dessus sur un dégradé sombre. */
@Composable
fun CommunityHeroCard(
    card: CommunityCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    reason: String? = null
) {
    Box(
        modifier
            .width(HERO_WIDTH)
            .height(HERO_HEIGHT)
            .springyClickable(HERO_SHAPE, onClick = onClick)
    ) {
        RecipeThumb(
            seed = card.familyId.toString(),
            imagePath = communityImage(card.imagePath ?: card.thumbPath),
            iconSize = 64.dp,
            cornerRadius = 26.dp,
            modifier = Modifier.fillMaxSize()
        )
        BottomScrim()
        Row(
            Modifier.align(Alignment.TopStart).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (card.official) OfficialBadge()
            if (card.variantCount > 1) GlassPill(variantsLabel(card.variantCount))
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PhotoPills(card)
            Text(
                card.title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                reason?.takeIf { it.isNotBlank() } ?: authorLabel(card.authorPseudo),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = if (reason.isNullOrBlank()) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Note et durée en pastilles « verre », rien quand la recette n'a ni l'une ni l'autre. */
@Composable
private fun PhotoPills(card: CommunityCard, modifier: Modifier = Modifier) {
    val rating = card.ratingAvg?.takeIf { card.ratingCount > 0 }
    if (rating == null && card.totalTimeMin == null) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        rating?.let { GlassPill(ratingValue(it), icon = Icons.Rounded.Star) }
        card.totalTimeMin?.let { GlassPill(formatDuration(it), icon = Icons.Outlined.Schedule) }
    }
}

/** « par @lea · 3 variantes », ou « Non vérifiée » en premier quand elle ne l'est pas. */
@Composable
private fun cardMeta(card: CommunityCard): String = listOf(
    if (card.verified) "" else stringResource(R.string.community_badge_unverified),
    authorLabel(card.authorPseudo),
    variantsLabel(card.variantCount)
).filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun BoxScope.BottomScrim() {
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(HERO_HEIGHT * SCRIM_PART)
            .clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f))))
    )
}

@Composable
fun variantsLabel(count: Int): String =
    if (count > 1) pluralStringResource(R.plurals.community_variants, count, count) else ""

private val TILE_WIDTH: Dp = 164.dp
private const val TILE_RATIO = 0.86f
private val TILE_SHAPE = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
private val HERO_WIDTH: Dp = 300.dp
private val HERO_HEIGHT: Dp = 228.dp
private val HERO_SHAPE = RoundedCornerShape(26.dp)
private const val SCRIM_PART = 0.7f
