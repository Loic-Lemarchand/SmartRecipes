package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import kotlin.math.abs
import kotlin.math.max

/**
 * Quantités citées dans les étapes (demandé par Loïc le 2026-12-24) : « ajouter 100 g de sucre »
 * n'est pas un texte figé, mais un renvoi à l'ingrédient de la liste.
 *
 * - À l'affichage ([text]) : recalculée pour le nombre de personnes choisi. Une quantité partielle
 *   (100 g de sucre sur 150) suit la même proportion ; une quantité plus grande que celle de la liste
 *   est une ancienne valeur, remplacée. Durées, températures et quantités « par personne » restent.
 * - À l'enregistrement ([follow]) : elle suit une quantité modifiée dans la liste.
 *
 * Le texte enregistré reste une phrase ordinaire : rien à migrer, et les anciennes versions, la
 * Communauté, les exports et l'IA la lisent sans code spécial. Dans le doute, le texte ne change pas.
 * Mêmes règles et mêmes cas sur le site (stepQuantities.ts, step_quantities.json).
 */
object StepQuantities {

    /** Écart toléré entre deux quantités égales (arrondis d'import). */
    private const val SAME = 0.02
    private const val PLURAL_FROM = 2.0

    /** Unités écrites en toutes lettres, gardées telles quelles et accordées ; les autres sont des symboles. */
    private val SPELLED =
        Regex("(?:cuill?[eè]res?|tablespoons?|teaspoons?|tasses?|cups?)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val SPOONS = setOf(UnitCode.TSP, UnitCode.TBSP)
    private val INVARIABLE = Regex(
        "(?:noix|anchois|jus|pois|ananas|maïs|mais|radis|riz)$|^(?:non|bio)$",
        RegexOption.IGNORE_CASE
    )
    private val WORD = Regex("\\p{L}+")
    private val LEADING_NUMBER = Regex("(?:\\d[\\d.,]*)?(?: ?[${StepMentions.FRACTIONS}⅜⅝⅞])?")
    private val ELIDED = Regex("(?:^|[^\\p{L}])d'$", RegexOption.IGNORE_CASE)
    private val PLURAL_ARTICLE = Regex("(?:^|[^\\p{L}])(les |des |the )$", RegexOption.IGNORE_CASE)
    private val STARTS_WITH_WORD = Regex(" *\\p{L}")
    private val SIBILANT = Regex("(?:sh|[^aeiou]ch)$", RegexOption.IGNORE_CASE)
    private val ENGLISH_ES = Regex("(?:bunch|dash|glass)es$", RegexOption.IGNORE_CASE)
    private val AL = Regex("(?:boc|anim)al$", RegexOption.IGNORE_CASE)

    private data class Edit(val start: Int, val end: Int, val text: String)
    private data class Target(val index: Int, val equal: Boolean)

    /** Texte de [step] avec les quantités de [recipe] pour [servings] personnes. */
    fun text(recipe: Recipe, step: Step, servings: Int? = null, system: UnitSystem = UnitSystem.METRIC): String =
        text(step.text, recipe.ingredients, recipe.servings, servings, system)

    fun text(
        text: String,
        ingredients: List<Ingredient>,
        recipeServings: Int?,
        requestedServings: Int?,
        system: UnitSystem = UnitSystem.METRIC
    ): String {
        val known = recipeServings != null && requestedServings != null && recipeServings > 0 && requestedServings > 0
        val factor = if (known) requestedServings!!.toDouble() / recipeServings!! else 1.0
        val edits = StepMentions.find(text, ingredients).mapNotNull { mention ->
            val target = resolve(mention, ingredients)
            if (mention.perPortion && !(target?.equal == true && mention.low > 1.0)) return@mapNotNull null
            val low = target?.let { corrected(mention, it, ingredients) } ?: mention.low
            if (factor == 1.0 && low == mention.low) return@mapNotNull null
            edit(text, mention, low * factor, mention.high?.times(factor), system)
        }
        return apply(text, edits)
    }

    /**
     * Recette [after] dont les étapes suivent les quantités modifiées depuis [before] : la quantité
     * entière prend la nouvelle, une quantité partielle garde sa proportion. Une étape réécrite, un
     * ingrédient retiré ou remplacé par un autre ne changent rien.
     */
    fun follow(before: Recipe, after: Recipe): Recipe {
        val newById = after.ingredients.associateBy { it.id }
        val next = before.ingredients.map { old ->
            newById[old.id]?.takeIf { StepIngredients.words(it.name) == StepIngredients.words(old.name) }
        }
        val oldText = before.steps.associate { it.id to it.text }
        return after.copy(
            steps = after.steps.map { step ->
                if (oldText[step.id] == step.text) {
                    step.copy(text = follow(step.text, before.ingredients, next))
                } else {
                    step
                }
            }
        )
    }

    /** [after] : même ordre que [before], null si l'ingrédient a disparu ou changé de nom. */
    internal fun follow(text: String, before: List<Ingredient>, after: List<Ingredient?>): String {
        val edits = StepMentions.find(text, before).mapNotNull { mention ->
            val target = resolve(mention, before) ?: return@mapNotNull null
            val old = Amount.of(before[target.index]) ?: return@mapNotNull null
            val next = after[target.index]?.let(Amount::of) ?: return@mapNotNull null
            val unchanged = old.sameUnit(next) && old.value == next.value
            val unrelated = !old.comparable(mention.said) || (!target.equal && mention.perPortion)
            when {
                unchanged || unrelated -> null
                old.comparable(next) && mention.said.comparable(next) -> {
                    val ratio = next.base / old.base
                    edit(text, mention, mention.low * ratio, mention.high?.times(ratio), UnitSystem.METRIC)
                }
                target.equal -> newUnit(text, mention, next)
                else -> null
            }
        }
        return apply(text, edits)
    }

    /** Ingrédient désigné par la mention : celui de même quantité, sinon le seul candidat. */
    private fun resolve(mention: StepMention, listed: List<Ingredient>): Target? {
        val equal = mention.candidates.firstOrNull { index ->
            val amount = Amount.of(listed[index])
            amount != null && amount.comparable(mention.said) && close(amount.base, mention.said.base)
        }
        if (equal != null) return Target(equal, equal = true)
        return mention.candidates.singleOrNull()?.let { Target(it, equal = false) }
    }

    private fun close(a: Double, b: Double): Boolean = abs(a - b) <= SAME * max(a, b)

    /** Une mention plus grande que toute la quantité de la liste est une ancienne valeur : la liste gagne. */
    private fun corrected(mention: StepMention, target: Target, listed: List<Ingredient>): Double {
        val amount = Amount.of(listed[target.index])
        val outdated = !target.equal && mention.exact && mention.high == null && amount != null &&
            amount.comparable(mention.said) && mention.said.base > amount.base
        return if (outdated) mention.low * amount!!.base / mention.said.base else mention.low
    }

    // --- Écriture ---

    private fun apply(text: String, edits: List<Edit>): String =
        edits.sortedByDescending { it.start }.fold(text) { out, e -> out.replaceRange(e.start, e.end, e.text) }

    /** Remplace la mention, en accordant le nom et l'article qui l'entourent. */
    private fun edit(source: String, mention: StepMention, low: Double, high: Double?, system: UnitSystem): Edit {
        val last = high ?: low
        val name = agree(source.substring(mention.amountEnd, mention.nameEnd), mention.last, last)
        val becomesSingular = last < PLURAL_FROM && mention.last >= PLURAL_FROM
        return withArticle(
            source,
            mention.start,
            max(mention.amountEnd, mention.nameEnd),
            written(mention, low, high, system) + name,
            becomesSingular
        )
    }

    /** « d'une orange » → « de 2 oranges » ; « les 3 oranges » → « 1 orange ». */
    private fun withArticle(source: String, start: Int, end: Int, text: String, becomesSingular: Boolean): Edit {
        val before = StepMentions.plain(source.substring(0, start))
        if (ELIDED.containsMatchIn(before)) return Edit(start - 1, end, "e $text")
        val article = if (becomesSingular) PLURAL_ARTICLE.find(before)?.groupValues?.get(1) else null
        if (article == null) return Edit(start, end, text)
        val kept = if (article.equals("des ", ignoreCase = true)) article.take(2) + " " else ""
        return Edit(start - article.length, end, kept + text)
    }

    /** Quantité écrite avec l'unité du texte : « 4 cuillères à soupe », « 1,5 kg ». */
    private fun written(mention: StepMention, low: Double, high: Double?, system: UnitSystem): String {
        val unit = mention.unit
        val last = high ?: low
        val spelled = mention.customUnit != null || mention.said.dimension == Dimension.COUNT ||
            SPELLED.matchesAt(mention.unitText, 0)
        if (!spelled && unit !in SPOONS) {
            val end = QuantityFormatter.format(last, unit, system)
            if (high == null) return end
            val start = QuantityFormatter.format(low, unit, system)
            val sameUnit = start.substringAfterLast(' ') == end.substringAfterLast(' ')
            return (if (sameUnit) number(low, unit, system) else start) + mention.separator + end
        }
        val first = if (high == null) "" else number(low, unit, system) + mention.separator
        val amount = first + number(last, unit, system)
        if (mention.unitText.isEmpty()) return amount
        if (!spelled) return "$amount ${mention.unitText}"
        val head = WORD.matchAt(mention.unitText, 0)?.value.orEmpty()
        return "$amount ${agree(head, mention.last, last)}${mention.unitText.drop(head.length)}"
    }

    private fun number(value: Double, unit: UnitCode?, system: UnitSystem): String =
        LEADING_NUMBER.matchAt(QuantityFormatter.format(value, unit, system), 0)?.value.orEmpty().trim()

    /** L'unité change de nature : « 200 g de carottes » → « 3 carottes », et l'inverse. */
    private fun newUnit(source: String, mention: StepMention, next: Amount): Edit {
        val amount = QuantityFormatter.format(next.value, next.unit, UnitSystem.METRIC, customUnit = next.customUnit)
        val hadUnit = mention.unitText.isNotEmpty()
        val after = StepMentions.plain(source.substring(mention.amountEnd))
        return when {
            hadUnit && next.isBare -> {
                val liaison = StepMentions.liaisonLength(after)
                val text = if (liaison > 0) "$amount " else amount
                withArticle(source, mention.start, mention.amountEnd + liaison, text, becomesSingular = false)
            }
            !hadUnit && !next.isBare && STARTS_WITH_WORD.matchesAt(after, 0) -> {
                val name = source.substring(mention.amountEnd, mention.nameEnd).trim()
                val text = "$amount ${IngredientText.withLiaison(name)}"
                withArticle(source, mention.start, mention.nameEnd, text, becomesSingular = false)
            }
            else -> withArticle(source, mention.start, mention.amountEnd, amount, becomesSingular = false)
        }
    }

    /** Accorde les mots de [text] si le nombre passe de singulier à pluriel, ou l'inverse. */
    private fun agree(text: String, from: Double, to: Double): String {
        val plural = to >= PLURAL_FROM
        if ((from >= PLURAL_FROM) == plural) return text
        return WORD.replace(text) { if (plural) pluralOf(it.value) else singularOf(it.value) }
    }

    private fun pluralOf(word: String): String = when {
        word.last().lowercaseChar() in "sxz" || INVARIABLE.containsMatchIn(word) -> word
        word.endsWith("eau", ignoreCase = true) -> word + "x"
        AL.containsMatchIn(word) -> word.dropLast(2) + "aux"
        SIBILANT.containsMatchIn(word) -> word + "es"
        else -> word + "s"
    }

    private fun singularOf(word: String): String = when {
        word.length <= 3 || INVARIABLE.containsMatchIn(word) -> word
        ENGLISH_ES.containsMatchIn(word) -> word.dropLast(2)
        word.endsWith("bocaux", ignoreCase = true) -> word.dropLast(3) + "al"
        word.endsWith("ss", ignoreCase = true) -> word
        word.last().lowercaseChar() in "sx" -> word.dropLast(1)
        else -> word
    }
}
