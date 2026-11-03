package com.smartrecipes.shared.domain.normalization

/**
 * Normalise un nom d'ingrédient (design §10.4). Sert de clé de fusion (liste de courses),
 * de recherche « Mon frigo » et de détection de doublons.
 *
 * Étapes : minuscules, sans accents, retrait des articles/prépositions de tête, pluriel simple
 * (`-s`/`-x` final retiré si le mot fait plus de 3 lettres, avec exceptions), espaces normalisés.
 */
object IngredientNameNormalizer {

    private val LEADING_WORDS = setOf("de", "d", "du", "des", "la", "le", "les", "of", "the")

    private val PLURAL_EXCEPTIONS = setOf(
        "riz", "noix", "anchois", "jus", "pois", "ananas", "brebis", "souris", "cours",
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

    private fun dropLeadingArticles(tokens: List<String>): List<String> {
        var index = 0
        while (index < tokens.size && tokens[index] in LEADING_WORDS) index++
        // Ne jamais tout supprimer : garder au moins le dernier mot.
        return if (index >= tokens.size) listOf(tokens.last()) else tokens.subList(index, tokens.size)
    }

    private fun singularize(word: String): String {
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
