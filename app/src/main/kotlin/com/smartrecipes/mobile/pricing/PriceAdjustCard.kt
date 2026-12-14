package com.smartrecipes.mobile.pricing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.pricing.PriceAdjust
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * « Mes prix par rapport à la moyenne » (2026-12-07, demandé par le propriétaire) : de 50 % moins
 * cher à 50 % plus cher, par pas de 5 %. Appliqué aux moyennes nationales sur la fiche recette et
 * la liste de courses ; les prix saisis avec « Je paie plutôt… » ne changent pas.
 */
@Composable
fun PriceAdjustCard(percent: Int, onChange: (Int) -> Unit) {
    var value by remember(percent) { mutableFloatStateOf(percent.toFloat()) }
    val label = adjustLabel(value.roundToInt())
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.padding(top = 10.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(stringResource(R.string.price_adjust_title), style = MaterialTheme.typography.titleSmall)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Slider(
                value = value,
                onValueChange = { value = it },
                onValueChangeFinished = { onChange(value.roundToInt()) },
                valueRange = PriceAdjust.MIN.toFloat()..PriceAdjust.MAX.toFloat(),
                steps = (PriceAdjust.MAX - PriceAdjust.MIN) / PriceAdjust.STEP - 1,
                modifier = Modifier.semantics { stateDescription = label }
            )
            Text(
                stringResource(R.string.price_adjust_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun adjustLabel(percent: Int): String = when {
    percent > 0 -> stringResource(R.string.price_adjust_more, percent)
    percent < 0 -> stringResource(R.string.price_adjust_less, abs(percent))
    else -> stringResource(R.string.price_adjust_average)
}
