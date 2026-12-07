package com.smartrecipes.mobile.ai

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.ai.AiQuotaMeter
import com.smartrecipes.shared.domain.ai.AiQuotaState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** À partir de combien d'appels restants la ligne passe en couleur d'alerte. */
private const val LOW_REMAINING = 3

/**
 * Limite gratuite du jour, montrée avant d'être atteinte (2026-12-07) : « IA : 17 analyses
 * restantes aujourd'hui sur 20 », en alerte à 3 ou moins, et l'heure de remise à zéro quand il n'en
 * reste plus. Rien si le quota n'est pas encore connu ou s'il n'y a pas de limite.
 */
@Composable
fun AiQuotaLine(state: AiQuotaState?, today: java.time.LocalDate, modifier: Modifier = Modifier) {
    val s = state ?: return
    val remaining = s.remaining(today) ?: return
    val colors = MaterialTheme.colorScheme
    val text = if (remaining == 0) {
        val reset = AiQuotaMeter.resetsAt(Instant.now()).atZone(ZoneId.systemDefault())
        stringResource(R.string.ai_quota_none, reset.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
    } else {
        pluralStringResource(R.plurals.ai_quota_remaining, remaining, remaining, s.limit)
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (remaining <= LOW_REMAINING) colors.error else colors.onSurfaceVariant,
        modifier = modifier
    )
}
