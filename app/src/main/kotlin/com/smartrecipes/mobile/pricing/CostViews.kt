package com.smartrecipes.mobile.pricing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.pricing.CostEstimate
import com.smartrecipes.shared.domain.pricing.LineCost
import com.smartrecipes.shared.domain.pricing.PriceEntry
import com.smartrecipes.shared.domain.pricing.PriceSource

/**
 * Coût estimé d'une recette, sous les ingrédients : « ≈ 2,40 € par portion · ≈ 9,60 € pour 4 », et
 * en petit la couverture. Un toucher ouvre le détail.
 *
 * Sous 60 % d'ingrédients estimés (2026-12-07, demandé : « il n'y a plus le prix total ? ») : total
 * partiel annoncé comme tel, « Au moins ≈ 9,60 € pour 4 » (avant : rien). Aucun ingrédient estimé : rien.
 */
@Composable
fun RecipeCostLine(estimate: CostEstimate, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (estimate.estimated == 0) return
    val perServing = estimate.perServing
    val people = estimate.servings
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            if (!estimate.displayable) {
                stringResource(R.string.price_at_least, formatEuro(estimate.total)) +
                    (people?.let { " · " + pluralStringResource(R.plurals.price_people, it, it) } ?: "")
            } else if (perServing != null && people != null) {
                stringResource(R.string.price_per_serving, formatEuro(perServing)) + " · " +
                    pluralStringResource(R.plurals.price_for_people, people, formatEuro(estimate.total), people)
            } else {
                stringResource(R.string.price_total, formatEuro(estimate.total))
            },
            style = MaterialTheme.typography.titleSmall
        )
        Text(
            stringResource(R.string.price_coverage, estimate.estimated, estimate.considered),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Détail : coût et source de chaque ingrédient, ingrédients non estimés, « Je paie plutôt… ». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CostDetailSheet(
    estimate: CostEstimate,
    userPrices: Map<String, Double>,
    onSetPrice: (String, Double?) -> Unit,
    onDismiss: () -> Unit
) {
    var editing by remember { mutableStateOf<PriceEntry?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.price_detail_title), style = MaterialTheme.typography.titleLarge)
            estimate.lines.filterIsInstance<LineCost.Estimated>().forEach { line ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            sourceLabel(line.entry),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("≈ " + formatEuro(line.cost), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { editing = line.entry }) {
                            Text(stringResource(R.string.price_i_pay), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val unknown = estimate.lines.filterIsInstance<LineCost.Unknown>().map { it.name }
            if (unknown.isNotEmpty()) {
                Text(
                    stringResource(R.string.price_not_estimated, unknown.joinToString(", ")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PriceDisclaimer()
        }
    }
    editing?.let { entry ->
        UserPriceDialog(
            entry = entry,
            current = userPrices[entry.key],
            onSave = {
                onSetPrice(entry.key, it)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
}

@Composable
private fun sourceLabel(entry: PriceEntry): String {
    val source = when (entry.source) {
        PriceSource.INSEE -> stringResource(R.string.price_source_insee)
        PriceSource.OPEN_PRICES -> stringResource(R.string.price_source_open_prices)
        PriceSource.WEB -> stringResource(R.string.price_source_web)
        PriceSource.USER -> stringResource(R.string.price_source_user)
    }
    val price = entry.price?.let { formatEuro(it) + " / " + stringResource(entry.basis.unitLabel()) }
    return listOfNotNull(source, entry.asOf?.takeIf { entry.source != PriceSource.USER }, price).joinToString(" · ")
}

/** « Je paie plutôt… » : prix de l'utilisateur, en euros par kilo, litre ou pièce. */
@Composable
private fun UserPriceDialog(entry: PriceEntry, current: Double?, onSave: (Double?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(entry.key) { mutableStateOf(current?.let { "%.2f".format(it) }.orEmpty()) }
    val value = text.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it > 0 }
    val unit = stringResource(entry.basis.unitLabel())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.price_dialog_title, entry.key)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.price_dialog_hint, unit)) },
                supportingText = entry.price?.takeIf { entry.source != PriceSource.USER }?.let {
                    { Text(stringResource(R.string.price_dialog_average, formatEuro(it), unit)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(value) }, enabled = value != null) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            if (current != null) {
                TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.price_reset)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

/** En-tête de la liste de courses : « ≈ 38 € · 4 articles non estimés ». */
@Composable
fun ShoppingCostLine(estimate: CostEstimate, modifier: Modifier = Modifier) {
    // Sous 60 % d'articles estimés : total partiel, « Au moins ≈ 12 € » (2026-12-07 ; avant : rien).
    if (estimate.estimated == 0) return
    val unknown = estimate.unknown
    val missing = if (unknown > 0) {
        " · " + pluralStringResource(R.plurals.price_items_not_estimated, unknown, unknown)
    } else {
        ""
    }
    val total = if (estimate.displayable) R.string.price_total else R.string.price_at_least
    Text(
        stringResource(total, formatEuro(estimate.total)) + missing,
        style = MaterialTheme.typography.titleSmall,
        modifier = modifier
    )
}

/** Petit texte sous la liste (demandé le 2026-12-07) : moyenne nationale, varie selon le lieu. */
@Composable
fun PriceDisclaimer(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.price_disclaimer),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}
