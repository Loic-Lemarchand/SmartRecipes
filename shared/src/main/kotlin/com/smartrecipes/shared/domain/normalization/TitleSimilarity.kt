package com.smartrecipes.shared.domain.normalization

import kotlin.math.min

/**
 * Similarité de titres par Jaro-Winkler sur titres normalisés (design §10.2, §3.2).
 * Normalisation : minuscules, sans accents, sans mots vides fr/en ni ponctuation.
 */
object TitleSimilarity {

    private val STOP_WORDS = setOf(
        "de", "des", "du", "la", "le", "les", "au", "aux", "a", "et", "ou", "un", "une",
        "the", "of", "and", "or", "with", "to", "for", "in", "on",
    )

    /** Normalise un titre pour la comparaison. */
    fun normalizeTitle(title: String): String {
        val base = TextNormalization.lowerNoAccents(title).replace(PUNCTUATION, " ")
        return base.split(WHITESPACE)
            .filter { it.isNotBlank() && it !in STOP_WORDS }
            .joinToString(" ")
    }

    /** Similarité (0..1) entre deux titres, après normalisation. */
    fun similarity(a: String, b: String): Double =
        jaroWinkler(normalizeTitle(a), normalizeTitle(b))

    /** Jaro-Winkler sur deux chaînes déjà normalisées (0..1). */
    fun jaroWinkler(s1: String, s2: String): Double {
        if (s1.isEmpty() && s2.isEmpty()) return 1.0
        val jaro = jaro(s1, s2)
        val prefix = commonPrefixLength(s1, s2)
        return jaro + prefix * SCALING * (1.0 - jaro)
    }

    private fun jaro(s1: String, s2: String): Double {
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        if (s1 == s2) return 1.0

        val matchDistance = (maxOf(s1.length, s2.length) / 2) - 1
        val s1Matches = BooleanArray(s1.length)
        val s2Matches = BooleanArray(s2.length)

        var matches = 0
        for (i in s1.indices) {
            val start = maxOf(0, i - matchDistance)
            val end = min(i + matchDistance + 1, s2.length)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0

        var transpositions = 0
        var k = 0
        for (i in s1.indices) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) transpositions++
            k++
        }
        val m = matches.toDouble()
        return (m / s1.length + m / s2.length + (m - transpositions / 2.0) / m) / 3.0
    }

    private fun commonPrefixLength(s1: String, s2: String): Int {
        val max = min(MAX_PREFIX, min(s1.length, s2.length))
        var count = 0
        while (count < max && s1[count] == s2[count]) count++
        return count
    }

    private const val SCALING = 0.1
    private const val MAX_PREFIX = 4

    private val PUNCTUATION = Regex("[.,;:()\\[\\]{}'\"/\\\\!?-]")
    private val WHITESPACE = Regex("\\s+")
}
