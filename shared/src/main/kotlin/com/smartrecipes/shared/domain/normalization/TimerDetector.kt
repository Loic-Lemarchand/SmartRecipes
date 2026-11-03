package com.smartrecipes.shared.domain.normalization

import kotlin.math.roundToInt

/**
 * Détecte une durée de minuteur dans le texte d'une étape (design §10.2, §10.4).
 *
 * Gère les formes simples (« 10 min », « 2 h », « 30 s »), composées (« 1 h 30 », « 1h30 »,
 * « 1 heure et demie »), et les plages (borne haute retenue). La première durée de l'étape est
 * retenue ; un résultat hors 1 s..24 h est ignoré.
 */
object TimerDetector {

    private const val MIN_SECONDS = 1
    private const val MAX_SECONDS = 24 * 3600

    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_PER_HOUR = 3600

    // « 1 h 30 », « 1h30 », « 2 heures 15 »
    private val COMPOUND = Regex(
        "(\\d+)\\s*(?:h|heures?|hours?|hrs?)\\s*(\\d{1,2})\\b",
        RegexOption.IGNORE_CASE,
    )

    // « 1 heure et demie », « 1 h et demie »
    private val HOUR_AND_HALF = Regex(
        "(\\d+)\\s*(?:h|heures?|hours?|hrs?)\\s*(?:et\\s+demie?|and\\s+a\\s+half)",
        RegexOption.IGNORE_CASE,
    )

    // Durée simple avec plage éventuelle : « 10 à 12 min », « 2-3 h », « 30 s »
    private val SIMPLE = Regex(
        "(\\d+(?:[.,]\\d+)?)\\s*(?:(?:à|a|-|–|to)\\s*(\\d+(?:[.,]\\d+)?))?\\s*" +
            "(h|heures?|hours?|hrs?|min(?:utes?)?|mn|s|sec(?:ondes?|onds?)?)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Renvoie la durée détectée en secondes, ou null si aucune durée valide. */
    fun detect(text: String): Int? {
        val normalized = TextNormalization.lowerNoAccents(text)

        firstMatchStart(HOUR_AND_HALF.find(normalized)) { match ->
            val hours = match.groupValues[1].toInt()
            return bound(hours * SECONDS_PER_HOUR + SECONDS_PER_HOUR / 2)
        }

        val compound = COMPOUND.find(normalized)
        val simple = SIMPLE.find(normalized)

        // Garder le match le plus en amont du texte.
        return when {
            compound != null && (simple == null || compound.range.first <= simple.range.first) ->
                bound(fromCompound(compound))
            simple != null -> bound(fromSimple(simple))
            else -> null
        }
    }

    private inline fun firstMatchStart(match: MatchResult?, block: (MatchResult) -> Unit) {
        if (match != null) block(match)
    }

    private fun fromCompound(match: MatchResult): Int {
        val hours = match.groupValues[1].toInt()
        val minutes = match.groupValues[2].toInt()
        return hours * SECONDS_PER_HOUR + minutes * SECONDS_PER_MINUTE
    }

    private fun fromSimple(match: MatchResult): Int {
        val low = match.groupValues[1].replace(',', '.').toDouble()
        val highRaw = match.groupValues[2]
        val value = if (highRaw.isNotEmpty()) highRaw.replace(',', '.').toDouble() else low
        val unit = match.groupValues[3]
        val secondsPerUnit = when {
            unit.startsWith("h") -> SECONDS_PER_HOUR
            unit.startsWith("min") || unit == "mn" -> SECONDS_PER_MINUTE
            else -> 1
        }
        return (value * secondsPerUnit).roundToInt()
    }

    private fun bound(seconds: Int): Int? =
        if (seconds in MIN_SECONDS..MAX_SECONDS) seconds else null
}
