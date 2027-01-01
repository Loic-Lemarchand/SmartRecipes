package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.detail.RecipeNotesCard
import com.smartrecipes.mobile.ui.components.MetaTile
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionHeader
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.shared.domain.community.PublicContent
import com.smartrecipes.shared.domain.community.PublicIngredient
import com.smartrecipes.shared.domain.community.toIngredient
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.normalization.StepQuantities
import java.util.UUID

/** Quantité affichée d'un ingrédient public (« 250 g », « 3 pots »), recalculée pour [requested] personnes. */
fun publicQuantity(i: PublicIngredient, servings: Int?, requested: Int? = null): String {
    val code = i.unit?.let { runCatching { UnitCode.valueOf(it) }.getOrNull() }
    return QuantityFormatter.format(
        i.quantity,
        code,
        UnitSystem.METRIC,
        servings,
        requested,
        customUnit = i.unit?.takeIf { code == null }
    )
}

fun difficultyLabel(value: String?): Int? = when (value) {
    "EASY" -> R.string.difficulty_easy
    "MEDIUM" -> R.string.difficulty_medium
    "HARD" -> R.string.difficulty_hard
    else -> null
}

/**
 * Temps, difficulté, description, ingrédients et étapes d'une version publique (refonte du 2026-12-19 :
 * même dessin que la fiche d'une recette à soi). Avec [onServings], un sélecteur de personnes recalcule
 * les quantités ; [servings] est alors le nombre choisi.
 */
fun LazyListScope.publicContentItems(
    content: PublicContent,
    servings: Int? = null,
    onServings: ((Int) -> Unit)? = null
) {
    item(key = "content_head") {
        val tiles = listOfNotNull(
            content.prepTimeMin?.let {
                Triple(Icons.Outlined.Schedule, stringResource(R.string.time_prep), formatDuration(it))
            },
            content.cookTimeMin?.let {
                Triple(Icons.Outlined.Whatshot, stringResource(R.string.time_cook), formatDuration(it))
            },
            content.totalTimeMin?.takeIf { content.prepTimeMin == null && content.cookTimeMin == null }
                ?.let { Triple(Icons.Outlined.Timer, stringResource(R.string.time_total), formatDuration(it)) },
            difficultyLabel(content.difficulty)?.let {
                Triple(Icons.Outlined.BarChart, stringResource(R.string.difficulty), stringResource(it))
            }
        )
        Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tiles.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiles.forEach { (icon, label, value) ->
                        MetaTile(label, value, modifier = Modifier.weight(1f), icon = icon)
                    }
                }
            }
            content.description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(stringResource(R.string.detail_tab_ingredients), modifier = Modifier.weight(1f))
                val shown = servings ?: content.servings
                when {
                    onServings != null && content.servings != null && shown != null ->
                        ServingsStepper(shown, onServings)
                    shown != null -> Text(
                        pluralStringResource(R.plurals.servings_short, shown, shown),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    itemsIndexed(content.ingredients, key = { index, _ -> "ingredient_$index" }) { index, ingredient ->
        val previous = content.ingredients.getOrNull(index - 1)?.group
        Column(Modifier.padding(horizontal = ScreenPadding)) {
            ingredient.group?.takeIf { it != previous }?.let {
                SectionLabel(it, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Text(
                    listOfNotNull(ingredient.name, ingredient.note).joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    publicQuantity(ingredient, content.servings, servings),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    item(key = "steps_head") {
        SectionHeader(
            stringResource(R.string.steps),
            modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 28.dp, bottom = 4.dp)
        )
    }
    val listed = content.ingredients.mapIndexed { index, i -> i.toIngredient(UUID.randomUUID(), index) }
    itemsIndexed(content.steps, key = { index, _ -> "step_$index" }) { index, step ->
        val text = StepQuantities.text(step.text, listed, content.servings, servings)
        StepRow(index + 1, text, step.timerSeconds, last = index == content.steps.lastIndex)
    }
    content.notes?.let {
        item(key = "recipe_notes") {
            RecipeNotesCard(it, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp))
        }
    }
}

/** « − 4 pers. + » dans une pilule, comme sur la fiche d'une recette à soi. */
@Composable
private fun ServingsStepper(servings: Int, onServings: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { onServings(servings - 1) }, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Rounded.Remove,
                contentDescription = stringResource(R.string.detail_fewer_servings),
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            pluralStringResource(R.plurals.servings_short, servings, servings),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.widthIn(min = 52.dp)
        )
        IconButton(onClick = { onServings(servings + 1) }, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = stringResource(R.string.detail_more_servings),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Étape en frise : numéro dans une pastille basilic, trait jusqu'à l'étape suivante, durée dessous. */
@Composable
private fun StepRow(number: Int, text: String, timerSeconds: Int?, last: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$number",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            if (!last) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(2.dp)
                        .weight(1f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }
        Column(
            Modifier.weight(1f).padding(top = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            timerSeconds?.takeIf { it > 0 }?.let {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        formatDuration((it + SECONDS_ROUND) / SECONDS_PER_MINUTE),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    }
}

private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_ROUND = 59
