package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode

/**
 * Résultat de l'analyse d'un texte d'ingrédient (design §10.4).
 *
 * @param quantity quantité principale (null si non quantifiable).
 * @param quantityMax borne haute d'une plage (« 2 à 3 »), sinon null.
 * @param unit unité canonique détectée, sinon null.
 * @param name reste du texte (nom de l'ingrédient), nettoyé des articles de tête.
 * @param note mention non quantifiable conservée (« selon le goût »), sinon null.
 * @param customUnit unité libre (« pots » dans « 3 pots de farine »), si [unit] est nul.
 */
data class ParsedQuantity(
    val quantity: Double?,
    val quantityMax: Double?,
    val unit: UnitCode?,
    val name: String,
    val note: String?,
    val customUnit: String? = null
)

/**
 * Analyse une quantité et une unité en tête d'un texte d'ingrédient (design §10.4) :
 * décimaux (virgule/point), fractions Unicode et ASCII, nombres en lettres fr/en 1..12,
 * « demi »/« half », « douzaine »/« dozen », plages, mentions non quantifiables.
 */
object QuantityParser {

    private val UNICODE_FRACTIONS = mapOf(
        '½' to 0.5, '⅓' to (1.0 / 3.0), '⅔' to (2.0 / 3.0),
        '¼' to 0.25, '¾' to 0.75, '⅛' to 0.125,
        '⅕' to 0.2, '⅖' to 0.4, '⅗' to 0.6, '⅘' to 0.8,
        '⅙' to (1.0 / 6.0), '⅚' to (5.0 / 6.0)
    )

    private val WORD_NUMBERS = mapOf(
        "un" to 1.0, "une" to 1.0, "deux" to 2.0, "trois" to 3.0, "quatre" to 4.0,
        "cinq" to 5.0, "six" to 6.0, "sept" to 7.0, "huit" to 8.0, "neuf" to 9.0,
        "dix" to 10.0, "onze" to 11.0, "douze" to 12.0,
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0,
        "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0,
        "nine" to 9.0, "ten" to 10.0, "eleven" to 11.0, "twelve" to 12.0,
        "demi" to 0.5, "demie" to 0.5, "half" to 0.5,
        "douzaine" to 12.0, "dozen" to 12.0
    )

    private val NON_QUANTIFIABLE = listOf(
        "selon le gout", "selon votre gout", "a votre gout", "au gout",
        "to taste", "qs", "q s", "q.s.", "as needed", "as desired"
    )

    private val RANGE_SEPARATOR = Regex("\\s*(?:a|to|-|–|/)\\s*")

    /** Un ou deux mots suivis d'un mot de liaison : « pots de », « tasse à café de ». */
    private val CUSTOM_UNIT_LEAD = Regex("^(\\p{L}+(?: \\p{L}+)?)\\s+(?:de |d'|d’|of )", RegexOption.IGNORE_CASE)

    /** Analyse [raw] et renvoie la quantité, l'unité et le nom restant. */
    fun parse(raw: String): ParsedQuantity {
        val trimmed = TextNormalization.collapseSpaces(raw)
        if (trimmed.isEmpty()) return ParsedQuantity(null, null, null, "", null)

        val normalized = TextNormalization.lowerNoAccents(trimmed)
        NON_QUANTIFIABLE.firstOrNull { normalized.contains(it) }?.let {
            return ParsedQuantity(null, null, null, cleanName(trimmed), trimmed)
        }

        var rest = trimmed
        var quantity: Double? = null
        var quantityMax: Double? = null

        val numberMatch = leadingNumber(rest)
        if (numberMatch != null) {
            quantity = numberMatch.value
            rest = rest.substring(numberMatch.consumedLength).trimStart()

            // Plage : séparateur suivi d'un second nombre.
            val rangeMatch = RANGE_SEPARATOR.matchAt(TextNormalization.lowerNoAccents(rest), 0)
            if (rangeMatch != null) {
                val afterSep = rest.substring(rangeMatch.value.length).trimStart()
                val second = leadingNumber(afterSep)
                if (second != null) {
                    quantityMax = second.value
                    rest = afterSep.substring(second.consumedLength).trimStart()
                }
            }
        }

        // Unité : premier à trois mots suivants résolus par le catalogue.
        // Un mot de liaison en tête (« de », « of ») est ignoré avant la recherche d'unité.
        rest = dropLeadingLiaison(rest)
        val (unit, afterUnit) = extractUnit(rest)
        if (unit == null && quantity != null) {
            customUnit(afterUnit)?.let { (custom, remaining) ->
                return ParsedQuantity(quantity, quantityMax, null, cleanName(remaining), null, custom)
            }
        }
        val name = cleanName(afterUnit)

        // « une pincée » => quantity 1, unit PINCH, name vide (le nom réel suit éventuellement).
        return ParsedQuantity(quantity, quantityMax, unit, name, null)
    }

    internal data class NumberMatch(val value: Double, val consumedLength: Int)

    /** Lit un nombre (décimal, fraction ASCII/Unicode, entier+fraction, ou mot) en tête. */
    internal fun leadingNumber(text: String): NumberMatch? {
        if (text.isEmpty()) return null

        // Fraction Unicode seule ou précédée d'un entier : « 1½ », « 1 ½ », « ½ ».
        val unicodeCombo = Regex("^(\\d+)?\\s*([${UNICODE_FRACTIONS.keys.joinToString("")}])")
            .find(text)
        if (unicodeCombo != null) {
            val whole = unicodeCombo.groupValues[1].toDoubleOrNull() ?: 0.0
            val frac = UNICODE_FRACTIONS.getValue(unicodeCombo.groupValues[2][0])
            return NumberMatch(whole + frac, unicodeCombo.value.length)
        }

        // Entier + fraction ASCII : « 1 1/2 ».
        val mixed = Regex("^(\\d+)\\s+(\\d+)\\s*/\\s*(\\d+)").find(text)
        if (mixed != null) {
            val whole = mixed.groupValues[1].toDouble()
            val num = mixed.groupValues[2].toDouble()
            val den = mixed.groupValues[3].toDouble()
            if (den != 0.0) return NumberMatch(whole + num / den, mixed.value.length)
        }

        // Fraction ASCII seule : « 1/2 ».
        val fraction = Regex("^(\\d+)\\s*/\\s*(\\d+)").find(text)
        if (fraction != null) {
            val num = fraction.groupValues[1].toDouble()
            val den = fraction.groupValues[2].toDouble()
            if (den != 0.0) return NumberMatch(num / den, fraction.value.length)
        }

        // Décimal (virgule ou point).
        val decimal = Regex("^\\d+(?:[.,]\\d+)?").find(text)
        if (decimal != null) {
            val value = decimal.value.replace(',', '.').toDouble()
            return NumberMatch(value, decimal.value.length)
        }

        // Nombre en lettres (premier mot).
        val wordMatch = Regex("^\\p{L}+").find(text)
        if (wordMatch != null) {
            val key = TextNormalization.lowerNoAccents(wordMatch.value)

            // « douzaine »/« dozen » éventuellement précédé d'un article ou d'un nombre
            // (« une douzaine » = 12, « a dozen » = 12, « deux douzaines » = 24).
            val dozenRegex = Regex(
                "^(\\p{L}+)\\s+(douzaines?|dozen)",
                RegexOption.IGNORE_CASE
            )
            val dozenMatch = dozenRegex.find(text)
            if (dozenMatch != null) {
                val leadKey = TextNormalization.lowerNoAccents(dozenMatch.groupValues[1])
                val multiplier = WORD_NUMBERS[leadKey] ?: 1.0
                return NumberMatch(multiplier * 12.0, dozenMatch.value.length)
            }

            WORD_NUMBERS[key]?.let { return NumberMatch(it, wordMatch.value.length) }
        }
        return null
    }

    /** Tente de résoudre une unité sur 1 à 3 mots en tête et renvoie le reste du texte. */
    private fun extractUnit(text: String): Pair<UnitCode?, String> {
        if (text.isEmpty()) return null to text
        val tokens = text.split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null to text

        for (count in minOf(4, tokens.size) downTo 1) {
            val candidate = tokens.take(count).joinToString(" ")
            val unit = UnitCatalog.resolve(candidate)
            if (unit != null) {
                val remaining = tokens.drop(count).joinToString(" ")
                return unit to remaining
            }
        }
        return null to text
    }

    /**
     * Unité libre en tête (« pots de farine » → « pots », « farine ») : seulement si un mot de
     * liaison suit, pour ne pas prendre « 3 feuilles » ou « 2 cubes » seuls pour une unité.
     */
    private fun customUnit(text: String): Pair<String, String>? {
        val match = CUSTOM_UNIT_LEAD.find(text) ?: return null
        val word = match.groupValues[1]
        val candidates = listOf(word, word.substringBefore(" "))
        val unit = candidates.firstOrNull { UnitCatalog.isCustomUnit(it) } ?: return null
        val remaining = text.substring(unit.length).trimStart()
        return unit.lowercase() to remaining
    }

    /** Retire un éventuel mot de liaison en tête (« de la », « d' », « of »…) une seule passe. */
    private fun dropLeadingLiaison(text: String): String {
        val leading = Regex("^(?:de la |d'|de l'|du |des |de |of the |of )", RegexOption.IGNORE_CASE)
        return leading.replaceFirst(text, "").trimStart()
    }

    /** Retire les articles/prépositions de liaison de tête (« de », « d' », « of »…). */
    private fun cleanName(text: String): String {
        var name = TextNormalization.collapseSpaces(text)
        val leading = Regex("^(?:de la |d'|de l'|du |des |de |of the |of )", RegexOption.IGNORE_CASE)
        var previous: String
        do {
            previous = name
            name = leading.replaceFirst(name, "").trimStart()
        } while (name != previous)
        return name
    }
}
