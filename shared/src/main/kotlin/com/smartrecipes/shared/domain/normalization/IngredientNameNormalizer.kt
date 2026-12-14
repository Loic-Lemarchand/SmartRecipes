package com.smartrecipes.shared.domain.normalization

/**
 * Normalise un nom d'ingrédient (design §10.4). Sert de clé de fusion (liste de courses),
 * de recherche « Mon frigo » et de détection de doublons.
 *
 * Étapes : minuscules, sans accents, retrait des articles/prépositions de tête, pluriel simple
 * (`-s`/`-x` final retiré si le mot fait plus de 3 lettres, avec exceptions), espaces normalisés.
 *
 * Les noms normalisés sont stockés (`normalized_name`). Avant le 2026-12-08, des mots invariables
 * étaient coupés (« paris » → « pari », « frais » → « frai ») ; [LEGACY] répare ces anciennes formes,
 * pour que `normalize(ancienne clé)` égale `normalize(nom brut)` et que les rapprochements tiennent.
 */
object IngredientNameNormalizer {

    private val LEADING_WORDS = setOf("de", "d", "du", "des", "la", "le", "les", "of", "the")

    private val PLURAL_EXCEPTIONS = setOf(
        "riz", "noix", "anchois", "jus", "pois", "ananas", "brebis", "souris", "cours",
        // Mots invariables (ajout du 2026-12-08, vus en production).
        "paris", "frais", "doux", "sans", "tous", "gras", "gros", "epais", "vieux", "roux", "mais", "radis",
        "panais", "cassis", "anis", "couscous", "houmous", "chips", "pays", "salsifis", "perdrix"
    )

    /** Anciennes formes coupées à tort, réparées (voir la description de l'objet). */
    private val LEGACY = mapOf(
        "pari" to "paris", "frai" to "frais", "dou" to "doux", "tou" to "tous", "gra" to "gras",
        "gro" to "gros", "epai" to "epais", "vieu" to "vieux", "rou" to "roux", "radi" to "radis",
        "panai" to "panais", "cassi" to "cassis", "ani" to "anis", "couscou" to "couscous",
        "houmou" to "houmous", "salsifi" to "salsifis", "perdri" to "perdrix"
    )

    fun normalize(raw: String): String {
        val base = TextNormalization.lowerNoAccents(raw)
            .replace(PUNCTUATION, " ")
        val tokens = base.split(WHITESPACE).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""

        val withoutLeading = dropLeadingArticles(tokens)
        val singularized = withoutLeading.map(::singularize)
        return singularized.joinToString(" ")
    }

    /**
     * Clé stockée ([normalize] d'une version antérieure) remise à jour : seules les anciennes formes
     * coupées à tort sont réparées, sans autre changement. À appliquer à la lecture des clés stockées.
     */
    fun repair(stored: String): String =
        if (stored.isEmpty()) stored else stored.split(' ').joinToString(" ") { LEGACY[it] ?: it }

    private fun dropLeadingArticles(tokens: List<String>): List<String> {
        var index = 0
        while (index < tokens.size && tokens[index] in LEADING_WORDS) index++
        // Ne jamais tout supprimer : garder au moins le dernier mot.
        return if (index >= tokens.size) listOf(tokens.last()) else tokens.subList(index, tokens.size)
    }

    private fun singularize(word: String): String {
        LEGACY[word]?.let { return it }
        if (word in PLURAL_EXCEPTIONS) return word
        if (word.length <= 3) return word
        return when {
            word.endsWith("s") || word.endsWith("x") -> word.dropLast(1)
            else -> word
        }
    }

    private val PUNCTUATION = Regex("[.,;:()\\[\\]{}'\"/\\\\]")
    private val WHITESPACE = Regex("\\s+")
}
