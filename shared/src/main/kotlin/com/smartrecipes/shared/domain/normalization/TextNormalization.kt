package com.smartrecipes.shared.domain.normalization

import java.text.Normalizer

/** Fonctions de normalisation de texte partagées (minuscules, suppression des accents). */
internal object TextNormalization {

    /** Minuscules + suppression des diacritiques (NFD puis retrait des marques). */
    fun lowerNoAccents(input: String): String {
        val lower = input.lowercase()
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return decomposed.replace(DIACRITICS, "")
    }

    /** Réduit les espaces multiples en un seul et retire les espaces de bord. */
    fun collapseSpaces(input: String): String = input.trim().replace(WHITESPACE, " ")

    private val DIACRITICS = Regex("\\p{Mn}+")
    private val WHITESPACE = Regex("\\s+")
}
