package com.smartrecipes.mobile.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.ai.WeekNutrition

/** État de la carte « Nutrition de la semaine ». */
data class WeekNutritionUi(
    val nutrition: WeekNutrition? = null,
    /** Recettes prévues dont la nutrition n'est pas encore estimée. */
    val missing: Int = 0,
    val estimating: Boolean = false,
    /** Mode IA avancée : l'estimation est possible. */
    val heavyAi: Boolean = false
)

/**
 * « Nutrition de la semaine » (2026-12-07) : total par personne des repas prévus et répartition de
 * l'énergie, comparée aux repères usuels. Les recettes non estimées le sont à la demande (IA avancée).
 */
@Composable
fun WeekNutritionCard(ui: WeekNutritionUi, onEstimate: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.week_nutrition_title), style = MaterialTheme.typography.titleMedium)
            val n = ui.nutrition
            if (n != null) {
                Text(
                    stringResource(R.string.week_nutrition_total, n.kcal, n.counted, n.planned),
                    style = MaterialTheme.typography.bodyMedium
                )
                Share(stringResource(R.string.week_nutrition_protein), n.proteinPct, n.proteinStatus(), "10–20 %")
                Share(stringResource(R.string.week_nutrition_carbs), n.carbsPct, n.carbsStatus(), "40–55 %")
                Share(stringResource(R.string.week_nutrition_fat), n.fatPct, n.fatStatus(), "35–40 %")
                Text(
                    stringResource(R.string.week_nutrition_note, n.fiberG),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            when {
                ui.estimating -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.week_nutrition_estimating),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
                ui.missing > 0 && ui.heavyAi -> FilledTonalButton(onClick = onEstimate) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        pluralStringResource(R.plurals.week_nutrition_estimate, ui.missing, ui.missing),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                ui.missing > 0 -> Text(
                    stringResource(R.string.week_nutrition_needs_ai),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Share(label: String, pct: Int, status: WeekNutrition.Status, range: String) {
    val colors = MaterialTheme.colorScheme
    val tint = when (status) {
        WeekNutrition.Status.OK -> colors.primary
        WeekNutrition.Status.LOW, WeekNutrition.Status.HIGH -> colors.tertiary
    }
    val verdict = when (status) {
        WeekNutrition.Status.LOW -> stringResource(R.string.week_nutrition_low)
        WeekNutrition.Status.OK -> stringResource(R.string.week_nutrition_ok)
        WeekNutrition.Status.HIGH -> stringResource(R.string.week_nutrition_high)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("$label · $pct %", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.week_nutrition_reference, verdict, range),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { (pct / 100f).coerceIn(0f, 1f) },
            color = tint,
            trackColor = colors.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
