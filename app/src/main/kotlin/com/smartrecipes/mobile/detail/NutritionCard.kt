package com.smartrecipes.mobile.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.ai.WeekNutrition

/** Sous ce seuil, l'IA juge elle-même son estimation peu fiable (quantités absentes ou floues). */
private const val ROUGH_CONFIDENCE = 0.5

/**
 * Nutrition par personne, sous les ingrédients et leur prix (refonte du 2026-12-21, à la place de la
 * carte « IA avancée » qui les repoussait vers le bas). [onEstimate] null : sans l'IA avancée, seule
 * une estimation déjà faite est montrée.
 */
@Composable
internal fun NutritionCard(nutrition: NutritionUi, onEstimate: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (nutrition !is NutritionUi.Ready && onEstimate == null) return
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val border = BorderStroke(1.dp, colors.outlineVariant)
    val full = modifier.fillMaxWidth()
    if (nutrition == NutritionUi.Idle && onEstimate != null) {
        Surface(onEstimate, full, shape = shape, color = colors.surfaceContainerLowest, border = border) {
            EstimateRow()
        }
        return
    }
    Surface(full, shape = shape, color = colors.surfaceContainerLowest, border = border) {
        when (nutrition) {
            is NutritionUi.Ready -> NutritionFacts(nutrition.estimate)
            is NutritionUi.Failed -> Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                Text(
                    nutrition.message.asString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.error
                )
                TextButton(onClick = { onEstimate?.invoke() }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.retry))
                }
            }
            else -> Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AiSpinner(size = 24.dp)
                Text(stringResource(R.string.ai_nutrition_loading), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Pas encore estimée : une seule ligne, touchable en entier. */
@Composable
private fun EstimateRow() {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Outlined.LocalFireDepartment, contentDescription = null, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ai_nutrition_estimate), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.ai_nutrition_estimate_detail),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun NutritionFacts(estimate: NutritionEstimate) {
    val colors = MaterialTheme.colorScheme
    // Même répartition de l'énergie que la carte de la semaine.
    val shares = WeekNutrition.of(listOf(estimate)) ?: return
    val macros = listOf(
        Macro(R.string.week_nutrition_protein, estimate.proteinG, shares.proteinPct, colors.primary),
        Macro(R.string.week_nutrition_carbs, estimate.carbsG, shares.carbsPct, SmartRecipesTheme.brand.accent),
        Macro(R.string.week_nutrition_fat, estimate.fatG, shares.fatPct, colors.tertiary)
    )
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text(
                stringResource(R.string.ai_nutrition),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "${estimate.kcal}",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    stringResource(R.string.ai_kcal) + " " + stringResource(R.string.ai_nutrition_per),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline()
                )
            }
        }
        if (macros.any { it.percent > 0 }) EnergyBar(macros)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            macros.forEach { MacroColumn(it, Modifier.weight(1f)) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val fiber = estimate.fiberG.takeIf { it > 0 }?.let { stringResource(R.string.ai_nutrition_fiber, it) }
            val rough = stringResource(R.string.ai_nutrition_rough).takeIf { estimate.confidence < ROUGH_CONFIDENCE }
            val basis = pluralStringResource(R.plurals.ai_nutrition_basis, estimate.servings, estimate.servings)
            // La remarque de l'IA dit déjà ce qui est incertain : le texte général ne sert qu'à défaut.
            listOfNotNull(fiber, estimate.note ?: rough, basis).forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

private class Macro(val label: Int, val grams: Int, val percent: Int, val color: Color)

/** Part de l'énergie apportée par chaque nutriment ; les valeurs sont écrites juste en dessous. */
@Composable
private fun EnergyBar(macros: List<Macro>) {
    Row(
        Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        macros.filter { it.percent > 0 }.forEach {
            Box(Modifier.weight(it.percent.toFloat()).height(10.dp).background(it.color))
        }
    }
}

@Composable
private fun MacroColumn(macro: Macro, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(macro.color, CircleShape))
            Text(
                stringResource(macro.label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            stringResource(R.string.ai_nutrition_share, macro.grams, macro.percent),
            style = MaterialTheme.typography.titleSmall
        )
    }
}
