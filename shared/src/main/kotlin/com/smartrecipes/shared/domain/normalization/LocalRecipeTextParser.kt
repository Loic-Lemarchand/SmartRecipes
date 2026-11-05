package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.ParsedIngredient
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.ParsedStep

/**
 * Analyse locale d'un texte de recette, sans IA ni réseau : solution de repli quand
 * `parse-recipe` (Gemini) est indisponible.
 *
 * - Rubriques reconnues (fr/en, accents et casse ignorés) : ingrédients, préparation/instructions,
 *   description, notes ; « nutrition », « équipement »… sont ignorées.
 * - Métadonnées « Clé : valeur » : personnes, temps de préparation/cuisson/total, source, cuisine, tags.
 * - Ingrédients : une ligne par ingrédient (puces retirées), « Pour la sauce : » = section ;
 *   « 200 g de pâtes, 30 g de parmesan » est coupé si chaque morceau a une quantité.
 * - Étapes : une ligne par étape, numéros retirés ; une ligne non numérotée prolonge l'étape
 *   numérotée précédente (texte replié).
 * - Sans rubrique : une ligne courte qui commence par une quantité est un ingrédient, une phrase
 *   est une étape.
 *
 * Le résultat est à vérifier : confiance [CONFIDENCE], sous le seuil du bandeau d'avertissement.
 */
object LocalRecipeTextParser {

    const val CONFIDENCE = 0.4

    private const val MAX_TITLE = 200
    private const val MAX_INGREDIENT_LINE = 120
    private const val MAX_HEADING = 40
    private const val MAX_META_LINE = 80
    private const val MAX_STEP_HEADER = 60
    private const val MAX_MINUTES = 10_080
    private const val MAX_SERVINGS = 100
    private const val MAX_WORD_QUANTITY_LINE = 40

    private val LEADING_DIGIT = Regex("^[0-9½⅓⅔¼¾⅛]")

    private enum class Section { INTRO, DESCRIPTION, INGREDIENTS, STEPS, NOTES, IGNORED }

    private val HEADINGS: Map<String, Section> = buildMap {
        listOf("ingredients", "ingredient", "liste des ingredients", "il vous faut", "what you need", "you will need")
            .forEach { put(it, Section.INGREDIENTS) }
        listOf(
            "preparation", "instructions", "instruction", "etapes", "etape", "methode", "method", "directions",
            "deroulement", "steps", "procedure", "realisation", "la recette"
        ).forEach { put(it, Section.STEPS) }
        listOf("description", "a propos", "about", "introduction", "intro").forEach { put(it, Section.DESCRIPTION) }
        listOf("notes", "note", "conseils", "conseil", "astuces", "astuce", "tips", "remarques")
            .forEach { put(it, Section.NOTES) }
        listOf(
            "nutrition",
            "valeurs nutritionnelles",
            "informations nutritionnelles",
            "nutrition facts",
            "equipement",
            "equipment",
            "materiel",
            "ustensiles"
        ).forEach { put(it, Section.IGNORED) }
    }

    private val BULLET =
        Regex(
            "^(?:[-–—•*·▪●]+|\\d{1,2}\\s*[.)]|(?:etape|étape|step)\\s*\\d{1,2}\\s*[:.)-]?)\\s*",
            RegexOption.IGNORE_CASE
        )
    private val NUMBERED = Regex("^(?:\\d{1,2}\\s*[.)]|(?:etape|étape|step)\\s*\\d{1,2})", RegexOption.IGNORE_CASE)
    private val MARKDOWN = Regex("^[#>*_\\s]+|[*_]+$")
    private val KEY_VALUE = Regex("^([^:]{2,30}):\\s*(.+)$")
    private val NUMBER = Regex("\\d{1,3}")
    private val DURATION = Regex(
        "(\\d{1,3})\\s*(?:h|heures?|hours?|hrs?)\\s*(\\d{1,2})?|(\\d{1,4})\\s*(?:min|minutes?|mn)",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_DESCRIPTION = Regex(
        "^(?:description|résumé|resume|summary|à propos|a propos)\\s*:\\s*(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val SERVINGS_PHRASE = Regex("^(?:pour|serves|recette pour)\\s+(\\d{1,3})\\b", RegexOption.IGNORE_CASE)

    private class Draft {
        var title: String? = null
        var servings: Int? = null
        var prep: Int? = null
        var cook: Int? = null
        var total: Int? = null
        var source: String? = null
        var cuisine: String? = null
        val tags = mutableListOf<String>()
        val intro = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val ingredients = mutableListOf<ParsedIngredient>()
        val steps = mutableListOf<String>()
        var sawHeading = false
        var section = Section.INTRO
        var group: String? = null
        var stepsNumbered = false
    }

    /** Analyse [text] ; null si aucun ingrédient ni étape n'a pu être reconnu. */
    fun parse(text: String): ParsedRecipe? {
        val d = Draft()
        for (raw in text.lines()) {
            val line = raw.trim().replace(MARKDOWN, "").trim()
            if (line.isNotEmpty()) readLine(d, line)
        }

        classifyLooseLines(d)
        if (d.ingredients.isEmpty() && d.steps.isEmpty()) return null

        return ParsedRecipe(
            title = d.title?.takeIf { it.isNotBlank() },
            description = (d.intro + d.notes.map { "Note : $it" }).joinToString("\n").ifBlank { null },
            servings = d.servings,
            prepTimeMin = d.prep,
            cookTimeMin = d.cook,
            totalTimeMin = d.total,
            difficulty = null,
            cuisine = d.cuisine,
            sourceUrl = d.source?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
            sourceName = null,
            imageUrl = null,
            language = null,
            tags = d.tags.distinct(),
            ingredients = d.ingredients,
            steps = d.steps.map { ParsedStep(it, timerSeconds = null) },
            confidence = CONFIDENCE
        )
    }

    /** Une ligne non vide : rubrique, métadonnée, ou contenu de la rubrique courante. */
    private fun readLine(d: Draft, line: String) {
        val heading = headingOf(line)
        if (heading != null) {
            d.section = heading
            d.group = null
            d.sawHeading = true
            // « Ingrédients pour 4 personnes : »
            if (d.servings == null) d.servings = servingsIn(line)
            return
        }
        // « Description : Une sauce… » sur une seule ligne, quelle que soit sa longueur.
        INLINE_DESCRIPTION.find(line)?.let { match ->
            d.intro += match.groupValues[1].trim()
            return
        }
        if (d.section != Section.STEPS && d.section != Section.IGNORED && readMeta(line, d)) return
        when (d.section) {
            Section.INTRO -> if (d.title == null) d.title = line.removeSuffix(":").take(MAX_TITLE) else d.intro += line
            Section.INGREDIENTS -> addIngredientLine(d, line)
            Section.STEPS -> addStepLine(d, line)
            Section.DESCRIPTION -> d.intro += line
            Section.NOTES -> d.notes += line
            Section.IGNORED -> Unit
        }
    }

    /** « Pour la sauce : » ouvre une section ; sinon un ou plusieurs ingrédients. */
    private fun addIngredientLine(d: Draft, line: String) {
        val item = line.replace(BULLET, "").trim()
        if (item.endsWith(":") && item.length > 1) {
            d.group = item.removeSuffix(":").trim()
        } else if (item.isNotEmpty()) {
            d.ingredients += splitIngredientLine(item).map { ingredient(it, d.group) }
        }
    }

    /** Une étape ; une ligne non numérotée prolonge l'étape numérotée précédente. */
    private fun addStepLine(d: Draft, line: String) {
        val numbered = NUMBERED.containsMatchIn(line)
        val item = line.replace(BULLET, "").trim()
        when {
            item.isEmpty() || (item.endsWith(":") && item.length < MAX_STEP_HEADER) -> Unit
            d.stepsNumbered && !numbered && d.steps.isNotEmpty() -> d.steps[d.steps.lastIndex] += " $item"
            else -> {
                if (numbered) d.stepsNumbered = true
                d.steps += item
            }
        }
    }

    /**
     * Lignes d'introduction restées sans rubrique : si les ingrédients manquent, celles qui
     * commencent par une quantité en deviennent ; si les étapes manquent (aucune rubrique
     * d'étapes), les phrases restantes deviennent des étapes.
     */
    private fun classifyLooseLines(d: Draft) {
        if (d.ingredients.isEmpty()) {
            val (ingredientLines, rest) = d.intro.partition { line ->
                splitIngredientLine(line.replace(BULLET, "").trim()).all(::looksLikeIngredient)
            }
            ingredientLines.forEach { line ->
                d.ingredients += splitIngredientLine(line.replace(BULLET, "").trim()).map {
                    ingredient(it, null)
                }
            }
            d.intro.clear()
            d.intro += rest
        }
        if (d.steps.isEmpty() && !d.sawHeading && d.ingredients.isNotEmpty()) {
            d.steps += d.intro.map { it.replace(BULLET, "").trim() }.filter { it.isNotEmpty() }
            d.intro.clear()
        }
    }

    /** Ligne « Clé : valeur » ou « Pour 4 personnes » reconnue et rangée ; vrai si consommée. */
    @Suppress("CyclomaticComplexMethod")
    private fun readMeta(line: String, d: Draft): Boolean {
        if (line.length > MAX_META_LINE) return false
        SERVINGS_PHRASE.find(line)?.let { match ->
            if (d.servings == null) d.servings = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..MAX_SERVINGS }
            return true
        }
        val match = KEY_VALUE.find(line) ?: return false
        val key = TextNormalization.lowerNoAccents(match.groupValues[1]).trim()
        val value = match.groupValues[2].trim()
        return when {
            key.startsWith("prep") || key == "temps de preparation" || key == "preparation time" ->
                minutesIn(value)?.also { d.prep = it } != null
            key.startsWith("cook") || key.startsWith("cuisson") || key == "temps de cuisson" ->
                minutesIn(value)?.also { d.cook = it } != null
            key.startsWith("total") || key == "temps total" || key == "duree" ->
                minutesIn(value)?.also { d.total = it } != null
            key in setOf("servings", "serves", "portions", "personnes", "pour", "yield", "rendement", "parts") ->
                servingsIn(value)?.also { d.servings = it } != null
            key in setOf("source", "url", "lien") -> true.also { d.source = value }
            key in setOf("cuisine", "origine") -> true.also { d.cuisine = value }
            key in setOf("tags", "categorie", "categories", "category", "mots-cles") ->
                true.also { d.tags += value.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() } }
            else -> false
        }
    }

    /** « 200 g de pâtes, 30 g de parmesan. » → deux ingrédients si chaque morceau a une quantité. */
    private fun splitIngredientLine(line: String): List<String> {
        val cleaned = line.trimEnd('.', ';').trim()
        val parts = cleaned.split(Regex("\\s*[,;]\\s*")).map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size > 1 && parts.all(::looksLikeIngredient)) parts else listOf(cleaned)
    }

    /** Commence par un chiffre ou une fraction, ou ligne courte à quantité en lettres (« une pincée de sel »). */
    private fun looksLikeIngredient(text: String): Boolean =
        text.length <= MAX_INGREDIENT_LINE && !text.endsWith("?") &&
            QuantityParser.parse(text).quantity != null &&
            (LEADING_DIGIT.containsMatchIn(text) || text.length <= MAX_WORD_QUANTITY_LINE)

    private fun ingredient(text: String, group: String?) =
        ParsedIngredient(group = group, quantity = null, unit = null, name = text, note = null, originalText = text)

    private fun headingOf(line: String): Section? {
        if (line.length > MAX_HEADING + 20) return null
        val key = TextNormalization.lowerNoAccents(line)
            .removeSuffix(":")
            .replace(Regex("\\s*\\(.*\\)$"), "")
            .replace(Regex("\\s+(?:pour|for)\\s+.*$"), "")
            .trim()
            .removeSuffix(":")
            .trim()
        if (key.length > MAX_HEADING) return null
        return HEADINGS[key]
    }

    private fun servingsIn(text: String): Int? =
        NUMBER.find(text)?.value?.toIntOrNull()?.takeIf { it in 1..MAX_SERVINGS }

    private fun minutesIn(text: String): Int? {
        val match = DURATION.find(text)
            ?: return NUMBER.find(text)?.value?.toIntOrNull()?.takeIf { it in 0..MAX_MINUTES }
        val (hours, extraMinutes, minutes) = match.destructured
        val value = if (hours.isNotEmpty()) hours.toInt() * 60 + (extraMinutes.toIntOrNull() ?: 0) else minutes.toInt()
        return value.takeIf { it in 0..MAX_MINUTES }
    }
}
