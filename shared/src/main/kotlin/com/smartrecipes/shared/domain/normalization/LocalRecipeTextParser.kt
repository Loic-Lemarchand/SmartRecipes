package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.ParsedIngredient
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.ParsedStep

/**
 * Analyse locale d'un texte de recette, sans IA ni réseau.
 *
 * Deux usages :
 * - **premier essai des imports gratuits** (2026-11-09, « se passer de l'IA pour les gratuits ») :
 *   texte collé ou lu par l'OCR du téléphone ; le résultat n'est gardé que s'il est complet
 *   ([Analysis.complete]), sinon l'IA prend le relais ;
 * - solution de repli quand `parse-recipe` (Gemini) est indisponible.
 *
 * Ce qui est reconnu :
 * - Rubriques (fr/en, accents, casse et émojis ignorés) : ingrédients, préparation/instructions,
 *   description ; « nutrition », « équipement »… sont ignorées.
 * - Notes ([LocalRecipeNotes]) : rubrique « Conseils », « Conservation »…, ou « Astuce : … » sur une
 *   ligne, même entre deux étapes ; elles ne sont ni des étapes, ni la description.
 * - Métadonnées « Clé : valeur » ou « Cuisson 30 min » : personnes, temps de
 *   préparation/cuisson/total, source, cuisine, tags ; « 4 personnes », « Serves 4 ».
 * - Légendes de réseaux sociaux : émojis en puce ou en fin de ligne retirés, lignes de mots-dièse
 *   ou de mentions ignorées, chiffres-émojis (« 1️⃣ ») lus comme des numéros.
 * - Ingrédients : une ligne par ingrédient (puces retirées), « Pour la sauce : » = section ;
 *   « 200 g de pâtes, 30 g de parmesan » est coupé si chaque morceau a une quantité ;
 *   « Farine : 200 g » ou « Farine ..... 200 g » est remis dans l'ordre (« 200 g farine ») ; une
 *   ligne coupée par la mise en page (OCR, « 200 g de chocolat noir à » + « pâtisser ») est recollée.
 * - Étapes : une ligne par étape, numéros retirés ; une ligne qui prolonge visiblement la
 *   précédente (pas de ponctuation finale, minuscule en tête, ou étapes numérotées) est recollée,
 *   césure comprise ; un seul long paragraphe est découpé en phrases. Une ligne numérotée ou qui
 *   commence par une action (« Préchauffez le four… ») dans la liste des ingrédients ouvre les étapes.
 * - Sans rubrique : une ligne courte qui commence par une quantité est un ingrédient, une phrase
 *   est une étape.
 *
 * Le résultat est à vérifier : confiance [CONFIDENCE], sous le seuil du bandeau d'avertissement.
 */
object LocalRecipeTextParser {

    const val CONFIDENCE = 0.4

    /** Résultat de l'analyse ; [complete] : assez structuré pour se passer de l'IA. */
    data class Analysis(val recipe: ParsedRecipe, val complete: Boolean)

    private const val MAX_TITLE = 200
    private const val MAX_INGREDIENT_LINE = 120
    private const val MAX_HEADING = 40
    private const val MAX_META_LINE = 80
    private const val MAX_STEP_HEADER = 60
    private const val MAX_MINUTES = 10_080
    private const val MAX_SERVINGS = 100
    private const val MAX_WORD_QUANTITY_LINE = 40
    private const val MIN_ACTION_STEP = 25
    private const val SPLIT_BLOCK_MIN = 250
    private const val SPLIT_MIN_SENTENCES = 3
    private const val SHORT_SENTENCE = 25
    private const val QUICK_MINUTES = 30
    private const val MIN_LANGUAGE_HITS = 3
    private const val LANGUAGE_MARGIN = 1.5
    private const val MIN_SHOUTED_TITLE = 4

    // Limites d'une analyse « complète » (au-delà : l'IA fait mieux).
    private const val GOOD_TITLE = 100
    private const val GOOD_MIN_INGREDIENTS = 2
    private const val GOOD_MAX_INGREDIENTS = 60
    private const val GOOD_MAX_STEPS = 40
    private const val GOOD_MAX_STEP = 1_200

    private val LEADING_DIGIT = Regex("^[0-9½⅓⅔¼¾⅛]")

    private enum class Section { INTRO, DESCRIPTION, INGREDIENTS, STEPS, NOTES, IGNORED }

    private val HEADINGS: Map<String, Section> = buildMap {
        listOf(
            "ingredients", "ingredient", "liste des ingredients", "il vous faut", "what you need", "you will need",
            "les ingredients", "ingredients necessaires", "pour la recette", "ce qu'il vous faut", "ingredient list"
        ).forEach { put(it, Section.INGREDIENTS) }
        listOf(
            "preparation", "instructions", "instruction", "etapes", "etape", "methode", "method", "directions",
            "deroulement", "steps", "procedure", "realisation", "la recette", "la preparation", "les etapes",
            "marche a suivre", "comment faire", "progression", "how to make", "how to make it", "how to",
            "method of preparation", "cooking instructions"
        ).forEach { put(it, Section.STEPS) }
        listOf("description", "a propos", "about", "introduction", "intro").forEach { put(it, Section.DESCRIPTION) }
        LocalRecipeNotes.HEADINGS.forEach { put(it, Section.NOTES) }
        listOf(
            "nutrition",
            "valeurs nutritionnelles",
            "informations nutritionnelles",
            "nutrition facts",
            "equipement",
            "equipment",
            "materiel",
            "ustensiles",
            // Interface capturée (2026-11-09) : commentaires, liens marchands sous une vidéo.
            "commentaires",
            "commentaire",
            "comments",
            "avis",
            "reviews",
            "produits sur amazon",
            "liens"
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
    private val SERVINGS_PHRASE =
        Regex("^(?:pour|serves|recette pour|makes|yields?)\\s+(\\d{1,3})\\b", RegexOption.IGNORE_CASE)

    /** « 4 personnes », « (6 pers.) », « 8 portions » : toute la ligne, jamais « 4 portions de fromage ». */
    private val SERVINGS_ALONE = Regex(
        "^\\(?(\\d{1,3})\\s*(?:personnes?|pers\\.?|portions?|parts?|people|servings?)\\s*\\)?[.!]?$",
        RegexOption.IGNORE_CASE
    )

    /** « Cuisson 30 min », « Temps de préparation - 15 min » (sans deux-points), en minuscules sans accents. */
    private val TIME_PHRASE = Regex(
        "^(temps de preparation|preparation|prep time|prep|temps de cuisson|cuisson|cook time|cooking time|" +
            "temps total|total time|total)\\.?\\s*[-–:]?\\s*(\\d.*)$"
    )

    // --- Interface capturée (2026-11-09) : barre d'état, minutage de vidéo, compteurs, pseudo ---
    private val STATUS_BAR = Regex(
        "^\\d{1,2}:\\d{2}(?:\\s+(?:[2-5]G\\+?|LTE|E|H\\+?|wi-?fi|\\d{1,3}\\s*%?))*$",
        RegexOption.IGNORE_CASE
    )
    private val VIDEO_TIME = Regex("^\\d{1,2}:\\d{2}\\s*/\\s*\\d{1,2}:\\d{2}")
    private val SOCIAL_UI = Regex(
        "[♥❤💬🔁↗👍]|\\b(?:partager|share|likes?|j'aime|vues|views|abonnés|followers|ajouter un commentaire)\\b",
        RegexOption.IGNORE_CASE
    )
    private val HANDLE = Regex("^@?[\\p{L}\\d]+(?:[._][\\p{L}\\d]+)+$")
    private const val MAX_UI_LINE = 60

    // --- Métadonnées sur une ligne (« Pour 4 pers. - Prép. 15 min - Cuisson 35 min », « 6 parts · 25 min ») ---
    private val META_SPLIT = Regex("\\s+[-–—|·•]\\s+|\\s*[|·•]\\s*|(?<=[\\p{L}\\d])\\.\\s+(?=\\p{Lu})")
    private val TITLE_SPLIT = Regex("\\s+[-–—|·]\\s+")
    private val READY_IN = Regex("^(?:ready in|pret en|prete en|en tout|duree)\\s*:?\\s*(\\d.*)$")
    private val REST_TIME = Regex("^(?:repos|rest|resting|marinade|refrigeration|attente)\\b.*")

    private sealed interface Meta {
        data class Servings(val count: Int) : Meta
        data class Time(val key: String, val minutes: Int) : Meta
        data object Ignored : Meta
    }

    // --- Nettoyage des lignes (légendes de réseaux sociaux, OCR) ---
    private const val DECORATION = "[\\p{So}\\p{Sk}&&[^°]]|[\\uFE0F\\u200D\\u20E3→⇒➜←↑↓]"
    private val LEADING_DECORATION = Regex("^(?:$DECORATION|\\s)+")
    private val TRAILING_DECORATION = Regex("(?:$DECORATION|\\s)+$")
    private val KEYCAP = Regex("^(\\d{1,2})\\uFE0F?\\u20E3\\s*")
    private val SOCIAL_TOKEN = Regex("[#@][\\p{L}\\p{N}_]+|https?://\\S+")
    private val LETTER_OR_DIGIT = Regex("[\\p{L}\\p{N}]")
    private val DOT_LEADER = Regex("\\s*(?:\\.{3,}|…{2,}|_{3,})\\s*")

    // --- Ingrédients et étapes ---
    private val TRAILING_QUANTITY = Regex(
        "^(\\p{L}[^\\d:]*?)\\s*[:\\-–]?\\s+(\\d+(?:[.,]\\d+)?(?:\\s*(?:à|-)\\s*\\d+)?\\s*" +
            "(?:g|kg|mg|cl|ml|l|dl|cs|cc|c\\.?\\s*à\\s*[sc]\\.?|tbsp|tsp|cups?|oz|lb|" +
            "sachets?|pincées?|gousses?|tranches?|pots?|boîtes?|verres?)?\\.?)$",
        RegexOption.IGNORE_CASE
    )
    private val CONNECTOR = Regex(
        "(?:\\s(?:de|du|des|à|au|aux|en|et|ou|avec|of|and|or|with)|\\sd['’]|[,(-])$",
        RegexOption.IGNORE_CASE
    )
    private val SENTENCE_BREAK = Regex("(?<=[.!?])\\s+(?=[A-ZÀÂÄÇÉÈÊËÎÏÔÖÙÛÜ])")
    private val TITLE_PREFIX = Regex(
        "^(?:la\\s+)?(?:recette|recipe)\\s*(?:[:\\-–]\\s*|de\\s+(?:la\\s+|l['’]|du\\s+|des\\s+)?|d['’])",
        RegexOption.IGNORE_CASE
    )
    private val ACTION_VERBS = setOf(
        "add", "bake", "beat", "blend", "boil", "bring", "chop", "combine", "cook", "cut", "drain", "fold", "fry",
        "grate", "heat", "let", "melt", "mix", "peel", "place", "pour", "preheat", "put", "remove", "roast",
        "season", "serve", "simmer", "slice", "spread", "stir", "transfer", "whisk"
    )
    private val FRENCH_ACTION = Regex("^[a-z]{3,}(?:ez|er|ir)$")

    private val FRENCH_WORDS = setOf(
        "de", "la", "le", "les", "et", "des", "du", "une", "un", "pour", "dans", "avec", "au", "aux", "sel", "four",
        "cuillere", "cuilleres", "puis", "sur"
    )
    private val ENGLISH_WORDS = setOf(
        "the", "and", "of", "to", "with", "for", "cup", "cups", "tbsp", "tsp", "oven", "until", "into", "salt", "then"
    )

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
        val notes = LocalRecipeNotes()
        val ingredients = mutableListOf<ParsedIngredient>()
        val steps = mutableListOf<String>()
        var sawHeading = false
        var section = Section.INTRO
        var group: String? = null
        var stepsNumbered = false

        /** Ingrédients et étapes trouvés sous leur rubrique (ou étapes repérées) : structure fiable. */
        var ingredientsFromHeading = false
        var stepsFromHeading = false
    }

    /** Analyse [text] ; null si aucun ingrédient ni étape n'a pu être reconnu. */
    fun parse(text: String): ParsedRecipe? = analyze(text)?.recipe

    /** Analyse [text] et dit si le résultat est assez complet pour se passer de l'IA. */
    fun analyze(text: String): Analysis? {
        val d = Draft()
        for (raw in text.lines()) {
            clean(raw)?.let { readLine(d, it) }
        }

        classifyLooseLines(d)
        if (d.ingredients.isEmpty() && d.steps.isEmpty()) return null

        val steps = splitBlock(d.steps)
        val language = languageOf(text)
        val recipe = ParsedRecipe(
            title = d.title?.let(::cleanTitle)?.takeIf { it.isNotBlank() },
            description = d.intro.joinToString("\n").ifBlank { null },
            notes = d.notes.text,
            servings = d.servings,
            prepTimeMin = d.prep,
            cookTimeMin = d.cook,
            totalTimeMin = d.total,
            difficulty = null,
            cuisine = d.cuisine,
            sourceUrl = d.source?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
            sourceName = null,
            imageUrl = null,
            language = language,
            tags = (d.tags + quickTag(d, language) + autoTags(d, language)).distinct(),
            ingredients = d.ingredients,
            steps = steps.map { ParsedStep(it, timerSeconds = null) },
            confidence = CONFIDENCE
        )
        return Analysis(recipe, isComplete(d, recipe))
    }

    /** Rubrique « Ingrédients » ou « Préparation », et ligne « Pour 4 personnes » : [RecipeTextSplitter]. */
    internal fun isIngredientsHeading(line: String): Boolean = sectionOf(line) == Section.INGREDIENTS

    internal fun isStepsHeading(line: String): Boolean = sectionOf(line) == Section.STEPS

    /** Étape numérotée (« 1. », « Étape 2 »). */
    internal fun isNumbered(line: String): Boolean = clean(line)?.let(NUMBERED::containsMatchIn) ?: false

    /** Ligne « 200 g de farine », avec ou sans puce ; ni une étape numérotée, ni une phrase. */
    internal fun isIngredientLine(line: String): Boolean {
        if (isNumbered(line)) return false
        val item = clean(line)?.replace(BULLET, "")?.trim().orEmpty()
        return LEADING_DIGIT.containsMatchIn(item) && item.last() !in ".!" && looksLikeIngredient(item)
    }

    internal fun isDetail(line: String): Boolean {
        val text = clean(line) ?: return true
        val named = sectionOf(line) != null || HANDLE.matches(text)
        return named || LocalRecipeNotes.isInline(text) || readMeta(text, Draft())
    }

    private fun sectionOf(line: String): Section? = clean(line)?.let(::headingOf)

    /**
     * Assez structuré pour se passer de l'IA : un titre court, des ingrédients sous leur rubrique
     * (la moitié au moins avec une quantité), des étapes sous leur rubrique ou numérotées, et rien
     * de démesuré. Sinon (texte libre, légende confuse) l'IA fait nettement mieux.
     */
    private fun isComplete(d: Draft, recipe: ParsedRecipe): Boolean {
        val title = recipe.title ?: return false
        val ingredients = recipe.ingredients
        val quantified = ingredients.count { QuantityParser.parse(it.name).quantity != null }
        return title.length <= GOOD_TITLE &&
            ingredients.size in GOOD_MIN_INGREDIENTS..GOOD_MAX_INGREDIENTS &&
            recipe.steps.size in 1..GOOD_MAX_STEPS &&
            d.ingredientsFromHeading &&
            (d.stepsFromHeading || d.stepsNumbered) &&
            quantified * 2 >= ingredients.size &&
            ingredients.none { it.name.length > MAX_INGREDIENT_LINE } &&
            recipe.steps.none { it.text.length > GOOD_MAX_STEP }
    }

    /**
     * Ligne nettoyée, ou null si elle ne porte rien : mots-dièse, mentions et liens seuls (légendes),
     * émojis de décoration en tête et en fin, pointillés d'alignement, balises Markdown.
     */
    private fun clean(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val onlySocial = SOCIAL_TOKEN.containsMatchIn(trimmed) &&
            !LETTER_OR_DIGIT.containsMatchIn(trimmed.replace(SOCIAL_TOKEN, ""))
        if (onlySocial || isInterface(trimmed)) return null
        val line = trimmed
            .replace(KEYCAP) { "${it.groupValues[1]}. " }
            .replace(LEADING_DECORATION, "")
            .replace(TRAILING_DECORATION, "")
            .replace(DOT_LEADER, " ")
            .replace(MARKDOWN, "")
            .trim()
        return line.ifEmpty { null }
    }

    /**
     * Ligne de l'interface capturée avec la recette (2026-11-09, captures d'écran) : barre d'état
     * (« 17:42 5G 82% »), minutage d'une vidéo, compteurs de mentions j'aime et de partages.
     */
    private fun isInterface(line: String): Boolean = STATUS_BAR.matches(line) || VIDEO_TIME.containsMatchIn(line) ||
        (line.length <= MAX_UI_LINE && SOCIAL_UI.containsMatchIn(line) && line.any { it.isDigit() }) ||
        line.equals("ajouter un commentaire…", ignoreCase = true) ||
        line.equals("ajouter un commentaire...", ignoreCase = true)

    /** Une ligne non vide : rubrique, métadonnée, ou contenu de la rubrique courante. */
    private fun readLine(d: Draft, line: String) {
        val heading = headingOf(line)
        if (heading != null) {
            d.section = heading
            d.group = null
            d.sawHeading = true
            d.notes.close()
            if (heading == Section.NOTES) d.notes.openSection(line)
            if (heading == Section.STEPS) d.stepsFromHeading = true
            if (heading == Section.INGREDIENTS) d.ingredientsFromHeading = true
            // « Ingrédients pour 4 personnes : »
            if (d.servings == null) d.servings = servingsIn(line)
            return
        }
        // « Description : Une sauce… » sur une seule ligne, quelle que soit sa longueur.
        INLINE_DESCRIPTION.find(line)?.let { match ->
            d.intro += match.groupValues[1].trim()
            return
        }
        val readable = d.section != Section.IGNORED && d.title != null
        if (readable && d.notes.readInline(line, inSection = d.section == Section.NOTES)) return
        if (d.section == Section.NOTES && d.stepsNumbered && d.notes.resumesSteps(line, d.steps.size)) {
            d.section = Section.STEPS
        }
        val metadata = when (d.section) {
            Section.NOTES -> LocalRecipeNotes.isMetadata(line)
            else -> d.section != Section.STEPS && d.section != Section.IGNORED
        }
        if (metadata && readMeta(line, d)) return
        when (d.section) {
            Section.INTRO -> when {
                d.title != null -> d.intro += line
                // Pseudo du compte capturé (« cuisine_de_camille ») : jamais le titre.
                HANDLE.matches(line) -> Unit
                else -> d.title = titleWithoutMeta(line.removeSuffix(":"), d).take(MAX_TITLE)
            }
            Section.INGREDIENTS -> addIngredientLine(d, line)
            Section.STEPS -> addStepLine(d, line)
            Section.DESCRIPTION -> d.intro += line
            Section.NOTES -> d.notes.add(line)
            Section.IGNORED -> Unit
        }
    }

    /**
     * « Pour la sauce : » ouvre une section ; une étape visible (numérotée, ou qui commence par une
     * action) ouvre les étapes ; une ligne coupée par la mise en page prolonge l'ingrédient
     * précédent ; sinon un ou plusieurs ingrédients.
     */
    private fun addIngredientLine(d: Draft, line: String) {
        val bulleted = BULLET.containsMatchIn(line)
        val item = line.replace(BULLET, "").trim()
        val previous = d.ingredients.lastOrNull()
        when {
            item.isEmpty() -> Unit
            item.endsWith(":") && item.length > 1 -> d.group = item.removeSuffix(":").trim()
            looksLikeStep(line, item) -> {
                d.section = Section.STEPS
                d.stepsFromHeading = true
                addStepLine(d, line)
            }
            !bulleted && previous != null && continuesIngredient(previous.name, item) -> {
                val joined = join(previous.name, item)
                d.ingredients[d.ingredients.lastIndex] = previous.copy(name = joined, originalText = joined)
            }
            else -> d.ingredients += splitIngredientLine(item).map { ingredient(reorder(it), d.group) }
                // Captures qui se chevauchent : même ligne dans la même section (« 150 g de sucre » de la
                // crème et de la meringue restent deux ingrédients).
                .filter { new -> d.ingredients.none { it.name == new.name && it.group == new.group } }
        }
    }

    /** Une étape ; une ligne qui prolonge visiblement la précédente lui est recollée. */
    private fun addStepLine(d: Draft, line: String) {
        val numbered = NUMBERED.containsMatchIn(line)
        val bulleted = BULLET.containsMatchIn(line)
        val item = line.replace(BULLET, "").trim()
        val last = d.steps.lastOrNull()
        when {
            item.isEmpty() || (item.endsWith(":") && item.length < MAX_STEP_HEADER) -> Unit
            last != null && !numbered && (d.stepsNumbered || (!bulleted && isWrapped(last, item))) ->
                d.steps[d.steps.lastIndex] = join(last, item)
            // Captures qui se chevauchent : la même étape lue deux fois n'est gardée qu'une fois.
            d.steps.contains(item) -> if (numbered) d.stepsNumbered = true
            else -> {
                if (numbered) d.stepsNumbered = true
                d.steps += item
            }
        }
    }

    /** Ligne de la liste d'ingrédients qui est en fait la première étape. */
    private fun looksLikeStep(line: String, item: String): Boolean {
        if (looksLikeIngredient(item)) return false
        // Phrase terminée par un point : « Papier sulfurisé pour la plaque » reste un ingrédient.
        val sentence = item.length >= MIN_ACTION_STEP && item.endsWith('.') && startsWithAction(item)
        return NUMBERED.containsMatchIn(line) || sentence
    }

    private fun startsWithAction(text: String): Boolean {
        val first = TextNormalization.lowerNoAccents(text.substringBefore(' ')).trim(',', '.', ';', ':')
        return first in ACTION_VERBS || FRENCH_ACTION.matches(first)
    }

    /** Ligne coupée par la mise en page : pas de ponctuation finale et minuscule en tête. */
    internal fun isWrapped(previous: String, next: String): Boolean =
        previous.last() !in ".!?…)" && next.first().isLowerCase()

    private fun continuesIngredient(previous: String, next: String): Boolean =
        next.first().isLowerCase() && CONNECTOR.containsMatchIn(previous)

    /** Recolle deux morceaux ; « fari- » + « ne » redonne « farine ». */
    internal fun join(previous: String, next: String): String {
        val hyphenated = previous.length > 1 && previous.endsWith("-") && previous[previous.length - 2].isLetter()
        return if (hyphenated && next.first().isLowerCase()) previous.dropLast(1) + next else "$previous $next"
    }

    /** Un seul long paragraphe d'étapes : une étape par phrase (les phrases très courtes restent groupées). */
    private fun splitBlock(steps: List<String>): List<String> {
        val only = steps.singleOrNull()?.takeIf { it.length >= SPLIT_BLOCK_MIN } ?: return steps
        val sentences = only.split(SENTENCE_BREAK).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size < SPLIT_MIN_SENTENCES) return steps
        val merged = mutableListOf<String>()
        sentences.forEach { s ->
            if (merged.isNotEmpty() && s.length < SHORT_SENTENCE) merged[merged.lastIndex] += " $s" else merged += s
        }
        return merged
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

    /** Ligne « Clé : valeur », « Cuisson 30 min » ou « Pour 4 personnes » reconnue et rangée ; vrai si consommée. */
    private fun readMeta(line: String, d: Draft): Boolean {
        if (line.length > MAX_META_LINE) return false
        // Plusieurs métadonnées sur une ligne : « Pour 6 personnes. Préparation : 20 min. Cuisson : 40 min. »
        val segments = line.split(META_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.size >= 2) {
            val metas = segments.map(::metaOf)
            if (metas.all { it != null }) {
                metas.filterNotNull().forEach { apply(it, d) }
                return true
            }
        }
        val servings = SERVINGS_PHRASE.find(line) ?: SERVINGS_ALONE.find(line)
        servings?.let { match ->
            if (d.servings == null) d.servings = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..MAX_SERVINGS }
            return true
        }
        TIME_PHRASE.find(TextNormalization.lowerNoAccents(line).trim())?.let { match ->
            if (readTime(match.groupValues[1], match.groupValues[2], d)) return true
        }
        val match = KEY_VALUE.find(line) ?: return false
        val key = TextNormalization.lowerNoAccents(match.groupValues[1]).trim()
        val value = match.groupValues[2].trim()
        return when {
            key in setOf("servings", "serves", "portions", "personnes", "pour", "yield", "rendement", "parts") ->
                servingsIn(value)?.also { d.servings = it } != null
            key in setOf("source", "url", "lien") -> true.also { d.source = value }
            key in setOf("cuisine", "origine") -> true.also { d.cuisine = value }
            key in setOf("tags", "categorie", "categories", "category", "mots-cles") ->
                true.also { d.tags += value.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() } }
            else -> readTime(key, value, d)
        }
    }

    /** Un morceau de ligne de métadonnées : personnes, temps, repos ; null s'il n'en est pas un. */
    private fun metaOf(segment: String): Meta? {
        val s = segment.trim().trimEnd('.', '!', ',')
        (SERVINGS_PHRASE.find(s) ?: SERVINGS_ALONE.find(s))?.let { match ->
            return match.groupValues[1].toIntOrNull()?.takeIf { it in 1..MAX_SERVINGS }?.let { Meta.Servings(it) }
        }
        val low = TextNormalization.lowerNoAccents(s).trim()
        if (REST_TIME.matches(low)) return Meta.Ignored
        TIME_PHRASE.find(low)?.let { match ->
            val key = match.groupValues[1]
            val minutes = minutesIn(match.groupValues[2]) ?: return null
            return Meta.Time(key, minutes)
        }
        READY_IN.find(low)?.let { match -> return minutesIn(match.groupValues[1])?.let { Meta.Time("total", it) } }
        // « 25 min », « 1 h 30 » seuls : le temps total.
        if (DURATION.matchEntire(low) != null) return minutesIn(low)?.let { Meta.Time("total", it) }
        return null
    }

    private fun apply(meta: Meta, d: Draft) {
        when (meta) {
            is Meta.Servings -> if (d.servings == null) d.servings = meta.count
            is Meta.Time -> when {
                meta.key.startsWith("prep") || meta.key.endsWith("preparation") -> d.prep = d.prep ?: meta.minutes
                meta.key.contains("cuisson") || meta.key.startsWith("cook") -> d.cook = d.cook ?: meta.minutes
                else -> d.total = d.total ?: meta.minutes
            }
            Meta.Ignored -> Unit
        }
    }

    /** « Curry de pois chiches — 4 portions — 35 min » : le titre, et les métadonnées rangées. */
    private fun titleWithoutMeta(line: String, d: Draft): String {
        val parts = line.split(TITLE_SPLIT)
        var end = parts.size
        while (end > 1 && metaOf(parts[end - 1]) != null) end--
        parts.subList(end, parts.size).mapNotNull(::metaOf).forEach { apply(it, d) }
        return parts.subList(0, end).joinToString(" – ").trim()
    }

    /** Temps de préparation, de cuisson ou total ; vrai si [value] contient une durée. */
    private fun readTime(key: String, value: String, d: Draft): Boolean {
        val minutes = minutesIn(value) ?: return false
        when {
            key.startsWith("prep") || key == "temps de preparation" || key == "preparation time" -> d.prep = minutes
            key.startsWith("cook") || key.startsWith("cuisson") || key == "temps de cuisson" -> d.cook = minutes
            key.startsWith("total") || key == "temps total" || key == "duree" -> d.total = minutes
            else -> return false
        }
        return true
    }

    /** « 200 g de pâtes, 30 g de parmesan. » → deux ingrédients si chaque morceau a une quantité. */
    private fun splitIngredientLine(line: String): List<String> {
        val cleaned = line.trimEnd('.', ';').trim()
        val parts = cleaned.split(Regex("\\s*[,;]\\s*")).map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size > 1 && parts.all(::looksLikeIngredient)) parts else listOf(cleaned)
    }

    /** « Farine : 200 g » → « 200 g farine » (la quantité en tête, comme l'attend [QuantityParser]). */
    private fun reorder(text: String): String {
        if (LEADING_DIGIT.containsMatchIn(text)) return text
        val match = TRAILING_QUANTITY.matchEntire(text) ?: return text
        val name = match.groupValues[1].trim()
        val quantity = match.groupValues[2].trim().trimEnd('.')
        return "$quantity ${name.replaceFirstChar { it.lowercase() }}"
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
        val key = LocalRecipeNotes.key(line)
            .replace(Regex("\\s*\\(.*\\)$"), "")
            .replace(Regex("\\s+(?:pour|for)\\s+.*$"), "")
            .replace(Regex("\\s+[-–—]\\s+.*$"), "")
            .trim()
            .removeSuffix(":")
            .trim()
        if (key.length > MAX_HEADING) return null
        return HEADINGS[key]
    }

    /** « Recette de la tarte aux pommes » → « Tarte aux pommes » ; « QUICHE LORRAINE » → « Quiche lorraine ». */
    private fun cleanTitle(title: String): String {
        // Émojis au milieu du titre (« BANANA BREAD 🍌 (sans beurre) ») retirés.
        val plain = title.replace(Regex(DECORATION), " ").replace(Regex("\\s+"), " ").trim()
        val stripped = plain.replace(TITLE_PREFIX, "").trim().ifEmpty { plain }
        val letters = stripped.filter { it.isLetter() }
        val shouted = letters.length >= MIN_SHOUTED_TITLE && letters.all { it.isUpperCase() }
        return (if (shouted) stripped.lowercase() else stripped).replaceFirstChar { it.uppercase() }
    }

    /** Français ou anglais d'après les mots courants ; null si le texte ne tranche pas. */
    private fun languageOf(text: String): String? {
        val words = TextNormalization.lowerNoAccents(text).split(Regex("[^a-z]+"))
        val french = words.count { it in FRENCH_WORDS }
        val english = words.count { it in ENGLISH_WORDS }
        return when {
            french >= MIN_LANGUAGE_HITS && french > english * LANGUAGE_MARGIN -> "fr"
            english >= MIN_LANGUAGE_HITS && english > french * LANGUAGE_MARGIN -> "en"
            else -> null
        }
    }

    /** « rapide » pour une recette française de 30 min au plus (même règle que le serveur, `_shared/tags.ts`). */
    /** Type de plat et ingrédients principaux déduits sans IA (vocabulaire français). */
    private fun autoTags(d: Draft, language: String?): List<String> = if (language == "fr") {
        AutoTags.derive(
            d.title?.let(::cleanTitle),
            d.ingredients.map { it.name }
        )
    } else {
        emptyList()
    }

    private fun quickTag(d: Draft, language: String?): List<String> {
        val total = d.total ?: if (d.prep != null || d.cook != null) (d.prep ?: 0) + (d.cook ?: 0) else null
        return if (language == "fr" && total != null && total in 1..QUICK_MINUTES) listOf("rapide") else emptyList()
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
