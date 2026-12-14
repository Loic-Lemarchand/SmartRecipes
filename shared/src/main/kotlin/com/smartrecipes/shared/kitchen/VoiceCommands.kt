package com.smartrecipes.shared.kitchen

import com.smartrecipes.shared.domain.normalization.TextNormalization

/** Commande vocale du mode cuisine mains libres. */
enum class VoiceCommand { NEXT, PREVIOUS, REPEAT, TIMER }

/**
 * Mains libres (2026-12-07, #10 de l'étude) : phrase entendue → commande. Quelques mots simples,
 * en français et en anglais (« suivant », « retour », « répète », « minuteur »). La reconnaissance
 * renvoie plusieurs hypothèses : la première qui contient une commande l'emporte. Pur.
 */
object VoiceCommands {

    private val WORDS: List<Pair<VoiceCommand, List<String>>> = listOf(
        VoiceCommand.PREVIOUS to listOf("precedent", "precedente", "retour", "reviens", "avant", "back", "previous"),
        VoiceCommand.NEXT to listOf("suivant", "suivante", "apres", "continue", "continuer", "next", "go on"),
        VoiceCommand.REPEAT to listOf("repete", "repeter", "relis", "relire", "redis", "repeat", "again", "read"),
        VoiceCommand.TIMER to listOf("minuteur", "minuterie", "chrono", "timer")
    )

    private val PATTERNS = WORDS.map { (command, words) ->
        command to Regex("(^|[^\\p{L}])(${words.joinToString("|") { Regex.escape(it) }})(?=[^\\p{L}]|$)")
    }

    fun parse(heard: List<String>): VoiceCommand? = heard.firstNotNullOfOrNull(::parse)

    fun parse(heard: String): VoiceCommand? {
        val text = TextNormalization.lowerNoAccents(heard)
        return PATTERNS.firstOrNull { (_, regex) -> regex.containsMatchIn(text) }?.first
    }
}
