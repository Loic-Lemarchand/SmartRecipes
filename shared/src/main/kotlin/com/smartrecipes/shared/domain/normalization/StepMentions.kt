package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.UnitCode

/** Valeur et unité, telles que dites dans une étape ou données par la liste. */
internal data class Amount(val value: Double, val unit: UnitCode?, val customUnit: String?) {

    val dimension: Dimension get() = unit?.dimension ?: Dimension.COUNT
    val base: Double get() = value * (unit?.baseFactor ?: 1.0)

    /** Compte sans unité : « 3 oranges ». */
    val isBare: Boolean get() = customUnit == null && (unit == null || unit == UnitCode.PIECE)

    fun sameUnit(other: Amount): Boolean = if (customUnit != null || other.customUnit != null) {
        customUnit != null && other.customUnit != null &&
            StepIngredients.words(customUnit) == StepIngredients.words(other.customUnit)
    } else {
        unit == other.unit
    }

    /** Deux quantités qui se comparent : deux masses, deux volumes, ou le même compte. */
    fun comparable(other: Amount): Boolean = when {
        dimension != other.dimension -> false
        dimension != Dimension.COUNT -> true
        else -> isBare || other.isBare || sameUnit(other)
    }

    companion object {
        fun of(ingredient: Ingredient): Amount? = ingredient.quantity?.takeIf { it > 0.0 }
            ?.let { Amount(it, ingredient.unit, ingredient.customUnit) }
    }
}

/**
 * Quantité trouvée dans une étape, avec les ingrédients de la liste qu'elle peut désigner.
 *
 * @param start début du nombre ; [amountEnd] fin de l'unité ; [nameEnd] fin du nom à accorder (sans unité seulement).
 * @param candidates indices dans la liste ; plusieurs quand le nom est ambigu (« chocolat »).
 * @param exact le nom de la liste est cité en entier : la liste peut corriger la mention.
 */
internal data class StepMention(
    val start: Int,
    val amountEnd: Int,
    val nameEnd: Int,
    val low: Double,
    val high: Double?,
    val separator: String,
    val unit: UnitCode?,
    val customUnit: String?,
    val unitText: String,
    val candidates: List<Int>,
    val exact: Boolean,
    val perPortion: Boolean
) {
    val said: Amount get() = Amount(low, unit, customUnit)
    val last: Double get() = high ?: low
}

/** Recherche des quantités d'ingrédients dans le texte d'une étape (web : stepQuantities.ts). */
internal object StepMentions {

    const val FRACTIONS = "½⅓⅔¼¾⅛⅕⅖⅗⅘⅙⅚"

    private const val DIGITS = "\\d{1,3}(?: \\d{3})+(?!\\d)|\\d+ ?[$FRACTIONS]|[$FRACTIONS]|\\d+ \\d+ ?/ ?\\d+|" +
        "\\d+ ?/ ?\\d+|\\d+(?:[.,]\\d+)?"
    private const val NUMBER_WORDS = "une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze|an?|one|two|" +
        "three|four|five|seven|eight|nine|ten|eleven|twelve"
    private const val NUMBER = "(?:$DIGITS|(?:$NUMBER_WORDS)(?!\\p{L}))"
    private val QUANTITY = Regex(
        "(?<![\\p{L}\\d.,/$FRACTIONS])($NUMBER)(?:( ?(?:à|to|ou|or|-|–) ?)($NUMBER))?",
        RegexOption.IGNORE_CASE
    )
    private val ARTICLE = Regex("(?:une?|an?)", RegexOption.IGNORE_CASE)
    private val THOUSANDS = Regex("\\d{1,3}(?: \\d{3})+")
    private val UNIT_WORD = Regex("\\p{L}+\\.?")
    private val NAME_WORD = Regex(" *(\\p{L}+)(')?")
    private val LIAISON = Regex(" *(?:de la |de l'|du |des |de |d'|of the |of )", RegexOption.IGNORE_CASE)

    /** « en 2 », « étape 3 », « thermostat 6 » : pas une quantité d'ingrédient. */
    private val NOT_A_QUANTITY = Regex(
        "(?:^|[^\\p{L}])(?:en|into|étape|etape|step|thermostat|th\\.?|n°|numéro)\\s*$",
        RegexOption.IGNORE_CASE
    )

    /** « 1 orange et demie » : le nombre continue après le nom. */
    private val AND_HALF = Regex(" (?:et demie?|and a half)(?!\\p{L})", RegexOption.IGNORE_CASE)

    /** « dans chaque verre », « un œuf à la fois » : ne dépend pas du nombre de personnes. */
    private val PER_PORTION = Regex(
        "\\b(?:a la fois|at a time|chaque|chacune?|each|apiece|" +
            "(?:par|per) (?:personne|portion|part|assiette|verre|verrine|ramequin|bol|moule|crepe|" +
            "person|serving|glass|plate|bowl))\\b"
    )
    private val SENTENCE_END = Regex("[.!?;](?= +\\p{Lu})|\\n")
    private val CLAUSE_END = Regex("[,;:()!?\\n]|\\.(?: |$)")

    /** Partie d'un ingrédient : « 3 jaunes d'œufs », « 2 yolks ». */
    private val EGG_PARTS = setOf("jaune", "blanc", "yolk", "white")
    private val PARTS = EGG_PARTS + setOf("zeste", "jus", "zest", "juice")

    /** « les 2 autres œufs » : mots sautés avant le nom. */
    private val SKIPPED = StepIngredients.DESCRIPTORS + setOf("autre", "other")

    /** Adjectif qui s'accorde avec le nom sans être dans la liste : « 2 œufs entiers ». */
    private val TRAILING = Regex(" (?:entiers?|entières?|moyens?|moyennes?)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val EGGS = setOf("oeuf", "egg")
    private val SPACES = Regex("[\\u00a0\\u202f\\u2009\\t]")
    private const val NAME_WINDOW = 80
    private const val UNIT_WORDS_MAX = 4
    private const val ABBREVIATION_MAX = 5
    private const val MIN_TAIL = 3

    /** Même longueur que le texte d'origine : espaces insécables et apostrophes unifiés. */
    fun plain(text: String): String = text.replace(SPACES, " ").replace('’', '\'')

    fun liaisonLength(text: String): Int = LIAISON.matchAt(text, 0)?.value?.length ?: 0

    private data class ReadUnit(val unit: UnitCode?, val customUnit: String?, val text: String, val end: Int) {
        val weighed: Boolean get() = unit != null && unit.dimension != Dimension.COUNT
    }

    private data class Named(val candidates: List<Int>, val exact: Boolean, val wordCount: Int)

    fun find(source: String, listed: List<Ingredient>): List<StepMention> {
        val text = plain(source)
        val keys = listed.map { keysOf(it.name) }
        return QUANTITY.findAll(text).mapNotNull { mention(text, it, listed, keys) }.toList()
    }

    private fun mention(
        text: String,
        match: MatchResult,
        listed: List<Ingredient>,
        keys: List<List<List<String>>>
    ): StepMention? {
        val start = match.range.first
        val end = match.range.last + 1
        val low = numberOf(match.groupValues[1])?.takeIf { it > 0.0 } ?: return null
        val high = match.groupValues[3].takeIf { it.isNotEmpty() }?.let(::numberOf)
        val before = text.substring(0, start)
        val unit = readUnitAt(text, end)
        val weighed = unit?.weighed == true
        if (!weighed && NOT_A_QUANTITY.containsMatchIn(before)) return null
        val amountEnd = unit?.end ?: end
        val after = text.substring(amountEnd)
        val clause = after.take(NAME_WINDOW).split(CLAUSE_END, 2).first()
        val liaison = liaisonLength(clause)
        val named = when {
            unit != null -> namedAt(clause.substring(liaison), keys)
            liaison == 0 -> namedAt(clause, keys)
            else -> null
        }
        val nameLength = if (unit == null && named != null) agreeableEnd(clause, named.wordCount) else 0
        val nameEnd = amountEnd + nameLength
        val target = named
            ?: unit?.takeIf { !weighed && liaison == 0 }?.let { onlyOneWith(it, listed) }
            ?: namedInFront(before, after, keys)
            ?: return null
        if (AND_HALF.matchesAt(text, nameEnd)) return null
        if (unit == null && ARTICLE.matches(match.groupValues[1])) {
            // « obtenir une crème lisse » n'est pas « 1 crème » : l'article seul demande le nom entier, compté.
            val counted = target.candidates.any { i ->
                listed[i].customUnit == null && (listed[i].unit?.dimension ?: Dimension.COUNT) == Dimension.COUNT
            }
            if (!target.exact || !counted) return null
        }
        return StepMention(
            start = start,
            amountEnd = amountEnd,
            nameEnd = nameEnd,
            low = low,
            high = high,
            separator = match.groupValues[2],
            unit = unit?.unit,
            customUnit = unit?.customUnit,
            unitText = unit?.text.orEmpty(),
            candidates = target.candidates,
            exact = target.exact,
            perPortion = PER_PORTION.containsMatchIn(TextNormalization.lowerNoAccents(sentenceAround(text, start)))
        )
    }

    /** Clés du nom, plus son dernier mot (« dark chocolate » → « chocolate »), la moins précise. */
    private fun keysOf(name: String): List<List<String>> {
        val keys = StepIngredients.keys(name)
        val tail = keys.firstOrNull()?.last()?.takeIf { it.length >= MIN_TAIL } ?: return keys
        return (keys + listOf(listOf(tail))).distinct()
    }

    private fun numberOf(text: String): Double? = if (THOUSANDS.matches(text)) {
        text.replace(" ", "").toDouble()
    } else {
        QuantityParser.leadingNumber(text)?.value
    }

    /** Unité à [from] (un à quatre mots, « c. à s. ») ; une unité libre demande un mot de liaison. */
    private fun readUnitAt(text: String, from: Int): ReadUnit? {
        var position = from
        while (position < text.length && text[position] == ' ') position++
        val start = position
        val ends = mutableListOf<Int>()
        while (ends.size < UNIT_WORDS_MAX) {
            val word = UNIT_WORD.matchAt(text, position) ?: break
            position += word.value.length
            if (text.getOrNull(position) == '\'') break
            ends += position
            if (text.getOrNull(position) != ' ') break
            position++
        }
        for (end in ends.reversed()) {
            val written = text.substring(start, end)
            val unit = UnitCatalog.resolve(written)
            if (unit != null) {
                // Le point final d'une phrase n'appartient pas à l'unité (« 100 grammes. »).
                val sentenceDot = written.endsWith(".") && written.length > ABBREVIATION_MAX &&
                    '.' !in written.dropLast(1)
                val kept = if (sentenceDot) end - 1 else end
                return ReadUnit(unit, null, text.substring(start, kept), kept)
            }
            if (UnitCatalog.isCustomUnit(written) && LIAISON.matchesAt(text, end)) {
                return ReadUnit(null, written, written, end)
            }
        }
        return null
    }

    /** Ingrédients dont le nom commence [text] : le plus de mots, puis la clé la plus précise. */
    private fun namedAt(text: String, keys: List<List<List<String>>>): Named? {
        val words = StepIngredients.words(text)
        val skipped = words.takeWhile { it in SKIPPED }.size
        bestMatch(words, skipped, keys)?.let { return it }
        val part = words.getOrNull(skipped)?.takeIf { it in PARTS } ?: return null
        var position = skipped + 1
        while (position < words.size && words[position] in StepIngredients.STOP_WORDS) position++
        bestMatch(words, position, keys)?.let { return it.copy(exact = false, wordCount = skipped + 1) }
        if (part !in EGG_PARTS) return null
        val eggs = keys.indices.filter { i -> keys[i].firstOrNull().orEmpty().any { it in EGGS } }
        return if (eggs.isEmpty()) null else Named(eggs, exact = false, wordCount = skipped + 1)
    }

    private fun bestMatch(words: List<String>, start: Int, keys: List<List<List<String>>>): Named? {
        if (start >= words.size) return null
        val found = keys.mapIndexedNotNull { index, all ->
            all.withIndex().firstNotNullOfOrNull { (rank, key) ->
                StepIngredients.matchAt(words, start, key)?.let { Triple(index, rank, it.last + 1) }
            }
        }
        return best(found)
    }

    /** [found] : ingrédient, rang de la clé (0 = nom entier), longueur ; les ex æquo restent candidats. */
    private fun best(found: List<Triple<Int, Int, Int>>): Named? {
        val length = found.maxOfOrNull { it.third } ?: return null
        val longest = found.filter { it.third == length }
        val rank = longest.minOf { it.second }
        return Named(longest.filter { it.second == rank }.map { it.first }, exact = rank == 0, wordCount = length)
    }

    /** « les 3 gousses » : l'unité seule suffit si un seul ingrédient la porte. */
    private fun onlyOneWith(unit: ReadUnit, listed: List<Ingredient>): Named? {
        val wanted = Amount(1.0, unit.unit, unit.customUnit)
        val same = listed.indices.filter { Amount(1.0, listed[it].unit, listed[it].customUnit).sameUnit(wanted) }
        return if (same.size == 1) Named(same, exact = false, wordCount = 0) else null
    }

    /** « le sucre (150 g) » : ingrédient dont le nom finit juste avant la parenthèse. */
    private fun namedInFront(before: String, after: String, keys: List<List<List<String>>>): Named? {
        val open = before.lastIndexOf('(')
        if (open < 0 || before.substring(open + 1).isNotBlank() || !after.startsWith(")")) return null
        val words = StepIngredients.words(before.substring(0, open).split(CLAUSE_END).last())
        val found = keys.mapIndexedNotNull { index, all ->
            all.withIndex().firstOrNull { (_, key) ->
                words.indices.any { StepIngredients.matchAt(words, it, key)?.last == words.lastIndex }
            }?.let { (rank, key) -> Triple(index, rank, key.size) }
        }
        return best(found)
    }

    /** Fin des [count] premiers mots de [text], arrêtée avant un mot de liaison (« pommes | de terre »). */
    private fun agreeableEnd(text: String, count: Int): Int {
        var end = 0
        for (i in 0 until count) {
            val word = NAME_WORD.matchAt(text, end) ?: break
            val stop = i > 0 && TextNormalization.lowerNoAccents(word.groupValues[1]) in StepIngredients.STOP_WORDS
            if (word.groupValues[2].isNotEmpty() || stop) break
            end += word.value.length
        }
        return if (end == 0) 0 else end + (TRAILING.matchAt(text, end)?.value?.length ?: 0)
    }

    private fun sentenceAround(text: String, at: Int): String {
        val ends = SENTENCE_END.findAll(text).map { it.range.first }.toList()
        val from = ends.lastOrNull { it < at }?.plus(1) ?: 0
        val to = ends.firstOrNull { it >= at } ?: text.length
        return text.substring(from, to)
    }
}
