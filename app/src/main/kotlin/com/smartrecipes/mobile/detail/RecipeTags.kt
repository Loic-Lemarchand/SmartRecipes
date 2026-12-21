package com.smartrecipes.mobile.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.DietRules
import com.smartrecipes.shared.domain.normalization.TagVocabulary

/** Puce de la fiche : étiquette de la recette, ou régime ([diet]) qu'aucun ingrédient ne contredit. */
internal data class TagChip(val text: String, val diet: Boolean)

/**
 * Régimes puis étiquettes, sans doublon : une recette étiquetée « végétarien » et de régime
 * végétarien n'a qu'une puce (l'étiquette, qui filtre la bibliothèque).
 */
internal fun tagChips(recipe: Recipe, dietName: (DietFlag) -> String): List<TagChip> {
    val diets = DietRules.safeFlags(recipe.dietFlags, recipe.ingredients.map { it.name })
        .sorted()
        .map(dietName)
        .filterNot { TagVocabulary.has(recipe.tags, it) }
    return diets.map { TagChip(it, diet = true) } + recipe.tags.map { TagChip(it, diet = false) }
}

/** Puces visibles quand la liste est repliée : une seule puce de trop ne se cache pas derrière « +1 ». */
internal fun collapsedCount(total: Int): Int = if (total <= MAX_COLLAPSED + 1) total else MAX_COLLAPSED

/** Recette avant et après l'ajout d'étiquettes par l'IA, pour l'annoncer et pouvoir l'annuler. */
data class TagsChange(val before: Recipe, val after: Recipe) {
    /** Nombre de puces nouvelles à l'écran (un régime contredit par un ingrédient n'est pas montré). */
    internal fun shownCount(dietName: (DietFlag) -> String): Int {
        val known = tagChips(before, dietName).map { TagVocabulary.key(it.text) }.toSet()
        return tagChips(after, dietName).count { TagVocabulary.key(it.text) !in known }
    }
}

private const val MAX_COLLAPSED = 5

/** En dessous de ce nombre de puces, « Compléter » reste visible sans déplier la liste. */
private const val FEW_TAGS = 3

/**
 * Étiquettes de la fiche (refonte du 2026-12-21) : repliées après quelques puces, avec à la suite la
 * proposition de l'IA ([onSuggest], null sans l'IA avancée) au lieu d'une carte à part.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecipeTags(
    recipe: Recipe,
    onTag: (String) -> Unit,
    suggesting: Boolean,
    onSuggest: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val dietNames = DietFlag.entries.associateWith { stringResource(dietLabel(it)) }
    val chips = tagChips(recipe, dietNames::getValue)
    if (chips.isEmpty() && onSuggest == null) return
    var expanded by rememberSaveable(recipe.id) { mutableStateOf(false) }
    val collapsed = collapsedCount(chips.size)
    val hidden = chips.size - collapsed
    val colors = MaterialTheme.colorScheme
    // Puces basses : la zone touchable s'étend déjà autour, sans écarter les lignes à 48 dp.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        FlowRow(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chips.take(if (expanded) chips.size else collapsed).forEach { chip ->
                if (chip.diet) {
                    Chip(chip.text, colors.primaryContainer, colors.onPrimaryContainer)
                } else {
                    Chip(chip.text, colors.surfaceContainerHigh, colors.onSurfaceVariant) { onTag(chip.text) }
                }
            }
            if (hidden > 0) {
                val more = pluralStringResource(R.plurals.tags_more_detail, hidden, hidden)
                Chip(
                    if (expanded) stringResource(R.string.tags_less) else stringResource(R.string.tags_more, hidden),
                    Color.Transparent,
                    colors.primary,
                    modifier = if (expanded) Modifier else Modifier.semantics { contentDescription = more }
                ) { expanded = !expanded }
            }
            val room = expanded || chips.size < FEW_TAGS
            if (onSuggest != null && (suggesting || room)) {
                SuggestChip(empty = chips.isEmpty(), suggesting = suggesting, onClick = onSuggest)
            }
        }
    }
}

@Composable
private fun SuggestChip(empty: Boolean, suggesting: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = !suggesting,
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = colors.primary,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (suggesting) {
                AiSpinner(size = 14.dp)
            } else {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            val label = when {
                suggesting -> R.string.tags_searching
                empty -> R.string.tags_suggest
                else -> R.string.tags_complete
            }
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Chip(
    text: String,
    background: Color,
    content: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val label = @Composable {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
    if (onClick == null) {
        Surface(modifier, shape = CircleShape, color = background, contentColor = content, content = label)
    } else {
        Surface(onClick, modifier, shape = CircleShape, color = background, contentColor = content, content = label)
    }
}
