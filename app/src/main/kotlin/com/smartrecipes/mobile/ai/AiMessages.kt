package com.smartrecipes.mobile.ai

import androidx.annotation.StringRes
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.i18n.UiText
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Message d'échec d'une fonction IA, le même partout : la vraie raison (quota du jour atteint et
 * heure de renouvellement, réseau, IA indisponible) plutôt qu'un « réessayez » sans explication.
 * Traduit à l'affichage ([UiText]).
 */
object AiMessages {

    fun of(
        error: ImportError,
        @StringRes noResult: Int = R.string.ai_error_no_result,
        now: LocalTime = LocalTime.now()
    ): UiText = when (error) {
        is ImportError.QuotaExceeded -> quota(error.retryAfterSeconds, now)
        is ImportError.Network -> UiText.of(R.string.ai_error_network)
        is ImportError.AiUnavailable, is ImportError.AiTimeout -> UiText.of(R.string.ai_error_unavailable)
        is ImportError.NoRecipeFound -> UiText.of(noResult)
        is ImportError.PayloadTooLarge -> UiText.of(R.string.ai_error_too_large)
        is ImportError.Unauthorized -> UiText.of(R.string.error_sign_in_again)
        is ImportError.InvalidInput -> UiText.of(R.string.ai_error_invalid_input)
        is ImportError.AccountRequired -> UiText.of(R.string.ai_error_account_required)
        else -> UiText.of(R.string.ai_error_generic)
    }

    /** « Quota d'IA du jour atteint : il se renouvelle à 01:00. » (heure au format de la langue). */
    fun quota(retryAfterSeconds: Int?, now: LocalTime = LocalTime.now()): UiText {
        val reset = retryAfterSeconds?.takeIf { it > 0 }
            ?.let { now.plusSeconds(it.toLong()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) }
        return if (reset != null) {
            UiText.of(
                R.string.ai_error_quota_until,
                reset
            )
        } else {
            UiText.of(R.string.ai_error_quota)
        }
    }
}
