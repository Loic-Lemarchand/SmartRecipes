package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.MetaTile
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionHeader
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.shared.domain.community.PublicContent
import com.smartrecipes.shared.domain.community.PublicIngredient
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter

/** Quantité affichée d'un ingrédient public (« 250 g », « 3 pots »). */
fun publicQuantity(i: PublicIngredient, servings: Int?): String {
    val code = i.unit?.let { runCatching { UnitCode.valueOf(it) }.getOrNull() }
    return QuantityFormatter.format(
        i.quantity,
        code,
        UnitSystem.METRIC,
        servings,
        null,
        customUnit = i.unit?.takeIf { code == null }
    )
}

fun difficultyLabel(value: String?): Int? = when (value) {
    "EASY" -> R.string.difficulty_easy
    "MEDIUM" -> R.string.difficulty_medium
    "HARD" -> R.string.difficulty_hard
    else -> null
}

/** Temps, difficulté, description, ingrédients et étapes d'une version publique. */
fun LazyListScope.publicContentItems(content: PublicContent) {
    item {
        val tiles = listOfNotNull(
            content.prepTimeMin?.let { stringResource(R.string.time_prep) to formatDuration(it) },
            content.cookTimeMin?.let { stringResource(R.string.time_cook) to formatDuration(it) },
            content.totalTimeMin?.takeIf { content.prepTimeMin == null && content.cookTimeMin == null }
                ?.let { stringResource(R.string.time_total) to formatDuration(it) },
            difficultyLabel(content.difficulty)?.let { stringResource(R.string.difficulty) to stringResource(it) },
            content.servings?.let { stringResource(R.string.servings) to "$it" }
        )
        Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (tiles.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiles.take(
                        MAX_TILES
                    ).forEach { (label, value) -> MetaTile(label, value, modifier = Modifier.weight(1f)) }
                }
            }
            content.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Titres de partie plus visibles (retour du propriétaire, 2026-12-14).
            SectionHeader(stringResource(R.string.detail_tab_ingredients), modifier = Modifier.padding(top = 12.dp))
        }
    }
    itemsIndexed(content.ingredients) { index, ingredient ->
        val previous = content.ingredients.getOrNull(index - 1)?.group
        Column(Modifier.padding(horizontal = ScreenPadding)) {
            ingredient.group?.takeIf { it != previous }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(ingredient.name, ingredient.note).joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    publicQuantity(ingredient, content.servings),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    item {
        SectionHeader(
            stringResource(R.string.steps),
            modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 28.dp, bottom = 4.dp)
        )
    }
    itemsIndexed(content.steps) { index, step ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(step.text, style = MaterialTheme.typography.bodyLarge)
                step.timerSeconds?.let {
                    Text(
                        "⏱ ${formatDuration((it + SECONDS_ROUND) / SECONDS_PER_MINUTE)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private const val MAX_TILES = 4
private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_ROUND = 59
