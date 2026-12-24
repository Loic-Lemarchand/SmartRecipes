package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Ingredient

/**
 * Ingrédients cités dans une étape, rappelés sous l'étape en cuisine (téléphone et montre).
 *
 * Corrigé le 2026-11-08 (« certains ingrédients cités n'ont pas leur quantité rappelée ») : le texte
 * de l'étape devait contenir le nom EXACT de l'ingrédient. « crème entière » manquait dans « la
 * crème », « gousses d'ail » dans « l'ail », « oeufs » dans « les œufs », « lardons fumés » dans
 * « les lardons ». La comparaison se fait maintenant sur des mots normalisés (minuscules, sans
 * accents, œ → oe, apostrophes, singulier), avec trois clés par ingrédient, de la plus précise à la
 * plus large :
 * 1. le nom complet (« pomme de terre ») ;
 * 2. ce qui suit une unité de mesure ou un contenant (« gousse d'ail » → « ail ») ;
 * 3. le premier mot significatif (« crème entière » → « crème »).
 * Un ingrédient trouvé seulement à l'intérieur d'un autre plus précis est écarté (« lait » dans
 * « lait de coco », « pomme » dans « pomme de terre »).
 */
object StepIngredients {

    fun inStep(stepText: String, ingredients: List<Ingredient>): List<Ingredient> {
        val words = words(stepText)
        if (words.isEmpty()) return emptyList()
        val found = ingredients.map { ingredient -> ingredient to matches(words, keys(ingredient.name)) }
        // Gardé si au moins une occurrence n'est pas contenue dans celle, plus longue, d'un autre.
        return found.filter { (ingredient, spans) ->
            spans.any { span ->
                found.none { (other, otherSpans) ->
                    other !== ingredient && otherSpans.any { it.encloses(span) }
                }
            }
        }.map { it.first }
    }

    /** Mots normalisés, dans l'ordre (articles gardés : ils séparent les mots en place). */
    internal fun words(text: String): List<String> =
        TextNormalization.lowerNoAccents(text.replace("œ", "oe").replace("Œ", "oe").replace("æ", "ae"))
            .replace(SEPARATORS, " ")
            .split(' ')
            .filter { it.isNotBlank() }
            .map(::singular)

    /** Clés de recherche d'un nom, de la plus précise à la plus large, sans mots vides. */
    internal fun keys(name: String): List<List<String>> {
        val tokens = words(name).filterNot { it.all(Char::isDigit) }
        val meaningful = tokens.filterNot { it in STOP_WORDS }
        if (meaningful.isEmpty()) return emptyList()
        val result = mutableListOf(meaningful)
        // « gousse d'ail », « pincée de sel », « cloves of garlic » : ce qui suit le contenant.
        val afterMeasure = meaningful.dropWhile { it in MEASURES }
        if (afterMeasure.isNotEmpty() && afterMeasure.size < meaningful.size) result += afterMeasure
        // Premier mot significatif (« crème entière » → « crème »), assez long pour être sûr.
        val head = afterMeasure.firstOrNull()
        if (head != null && head.length >= MIN_HEAD && head !in DESCRIPTORS) result += listOf(head)
        return result.distinct()
    }

    /** Occurrences (positions dans [words]) de la première clé trouvée ; vide si aucune. */
    private fun matches(words: List<String>, keys: List<List<String>>): List<IntRange> {
        for (key in keys) {
            val spans = words.indices.mapNotNull { matchAt(words, it, key) }
            if (spans.isNotEmpty()) return spans
        }
        return emptyList()
    }

    /** [span] strictement contenu dans cette occurrence plus longue. */
    private fun IntRange.encloses(span: IntRange): Boolean =
        last - first > span.last - span.first && span.first >= first && span.last <= last

    internal fun matchAt(words: List<String>, start: Int, key: List<String>): IntRange? {
        if (!same(words[start], key.first())) return null
        var position = start
        for (part in key.drop(1)) {
            position++
            // « pommes de terre », « jaune d'œuf » : mots vides tolérés entre les mots de la clé.
            while (position < words.size && words[position] in STOP_WORDS && !same(words[position], part)) position++
            if (position >= words.size || !same(words[position], part)) return null
        }
        return start..position
    }

    /** Même mot, ou verbe tiré de l'ingrédient : « beurrer », « poivrer », « sucrer », « fariner ». */
    private fun same(word: String, part: String): Boolean = word == part || word == part + "r"

    /** Singulier simple, le même des deux côtés (mots courts et invariables gardés). */
    private fun singular(word: String): String = when {
        word.length <= 3 || word in INVARIABLE -> word
        word.endsWith("aux") -> word.dropLast(3) + "al"
        word.endsWith("s") || word.endsWith("x") -> word.dropLast(1)
        else -> word
    }

    private const val MIN_HEAD = 3
    private val SEPARATORS = Regex("[^a-z0-9]+")
    private val INVARIABLE = setOf("riz", "noix", "anchois", "jus", "pois", "ananas", "brebis", "maïs", "mais", "radis")

    internal val STOP_WORDS = setOf(
        "de", "d", "du", "des", "la", "le", "les", "l", "un", "une", "a", "au", "aux", "en", "et", "ou", "pour",
        "avec", "sans", "of", "the", "an", "and", "or", "with", "to", "some"
    )

    /** Unités et contenants : « 2 gousses d'ail » parle d'ail. */
    private val MEASURES = setOf(
        "gousse", "pincee", "brin", "branche", "botte", "sachet", "tranche", "feuille", "cuillere", "cuil", "cas",
        "cac", "verre", "tasse", "boite", "pot", "morceau", "filet", "poignee", "noisette", "noix", "trait",
        "tablette", "carre", "barquette", "paquet", "bouquet", "tige", "rondelle", "clove", "pinch",
        "sprig", "slice", "cup", "tablespoon", "teaspoon", "tbsp", "tsp", "can", "jar", "piece", "handful", "bunch",
        "dash", "stick", "bag", "kg", "g", "mg", "l", "cl", "ml", "dl", "oz", "lb"
    )

    /** Mots qui ne désignent pas l'ingrédient à eux seuls. */
    internal val DESCRIPTORS = setOf(
        "petit", "petite", "gros", "grosse", "grand", "grande", "beau", "belle", "frai", "fraiche", "fresh",
        "large", "small", "big"
    )
}
