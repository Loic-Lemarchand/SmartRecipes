package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.RecipeChoice
import java.net.URI

/**
 * Repère sur l'appareil, sans IA ni quota, un texte qui contient plusieurs recettes bien
 * présentées (chacune son titre, sa rubrique « Ingrédients » et ses étapes) ou plusieurs liens.
 * Prudent : au moindre doute ([Result.Unsure]), c'est l'IA qui tranche. Un plat en plusieurs parties
 * (« Pâte », « Garniture »… chacune avec ses ingrédients) reste une seule recette.
 */
object RecipeTextSplitter {

    sealed interface Result {
        data object Single : Result
        data class Several(val choices: List<RecipeChoice>) : Result
        data object Unsure : Result
    }

    private data class Line(val start: Int, val text: String)

    /** Rubrique d'ingrédients à la ligne [heading] ; son titre se cherche à partir de [from]. */
    private data class Block(val from: Int, val heading: Int)

    private const val MAX_TITLE = 80
    private const val MAX_LINK_TEXT = 80
    private const val MIN_LINK_LABEL = 3
    private val URL = Regex("https?://[^\\s<>\"]+")
    private val LIST_ITEM = Regex("^(?:[-–—•*·▪●]|\\d)")
    private const val PART_NAMES = "(?:pates?|garniture|sauce|creme|glacage|appareil|topping|finitions?|montage|" +
        "assemblage|decoration|marinade|base|nappage|sirop|fond|accompagnement|dough|crust|filling|frosting|icing|" +
        "glaze|dressing)"

    /** Partie d'un plat à coup sûr : « Garniture », « La pâte », « Pour la meringue ». */
    private val PART = Regex("^(?:(?:pour|for)\\s+(?:la|le|les|l'|the)\\b.*|(?:(?:la|le|les|the)\\s+)?$PART_NAMES)$")

    /** Partie ou plat, le titre ne suffit pas : « Crème pâtissière », mais « Crème brûlée ». */
    private val MAYBE_PART = Regex("^(?:(?:la|le|les|the)\\s+)?$PART_NAMES\\b.*")

    fun split(text: String): Result {
        links(text)?.let { return Result.Several(it) }
        val lines = linesOf(text)
        val blocks = blocksOf(lines)
        if (blocks.size < 2) return if (restarts(lines)) Result.Unsure else Result.Single
        val titles = blocks.map { titleOf(lines, it) }
        // Toutes les parties après la première sont des sous-préparations : un seul plat.
        if (titles.drop(1).all { it != null && isPart(lines[it].text) }) return Result.Single
        if (titles.any { it == null }) return Result.Unsure

        val starts = titles.filterNotNull().map { lines[it].start }
        val choices = starts.mapIndexed { i, start ->
            val end = starts.getOrNull(i + 1) ?: text.length
            val analysis = LocalRecipeTextParser.analyze(text.substring(start, end))
            val recipe = analysis?.takeIf { it.complete }?.recipe
            val title = recipe?.title ?: return Result.Unsure
            // « Crème brûlée, pour 4 personnes » est un plat ; sans nombre de personnes, l'IA tranche.
            if (isPart(title) || (MAYBE_PART.matches(plain(title)) && recipe.servings == null)) return Result.Unsure
            RecipeChoice(title = title, start = start, end = end)
        }
        return if (choices.distinctBy { it.title.lowercase() }.size == choices.size) {
            Result.Several(choices)
        } else {
            Result.Unsure
        }
    }

    /** Message fait surtout de liens (au moins deux) : une recette par lien ; sinon null. */
    fun links(text: String): List<RecipeChoice>? {
        if (URL.findAll(text).take(2).count() < 2) return null
        val choices = LinkedHashMap<String, RecipeChoice>()
        var label = ""
        var otherText = 0
        for (line in text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }) {
            val urls = URL.findAll(line).map { it.value.trimEnd('.', ',', ';', ')') }.toList()
            val words = line.replace(URL, " ").trim(' ', '-', '–', '—', ':', '•', '*', '\t')
            otherText += words.length
            if (urls.isEmpty()) {
                label = words
                continue
            }
            urls.forEach { url ->
                val key = UrlNormalizer.normalize(url) ?: return@forEach
                val name = words.takeIf { urls.size == 1 && it.length >= MIN_LINK_LABEL } ?: label
                choices.getOrPut(key) { RecipeChoice(title = name.take(MAX_TITLE).ifBlank { nameOf(url) }, url = url) }
                label = ""
            }
        }
        return choices.values.toList().takeIf { it.size >= 2 && otherText <= it.size * MAX_LINK_TEXT }
    }

    private fun linesOf(text: String): List<Line> {
        var start = 0
        return text.split('\n').map { raw -> Line(start, raw.trim()).also { start += raw.length + 1 } }
    }

    /**
     * Des ingrédients reprennent après les étapes, sans rubrique : une autre recette commence sans
     * doute, que l'analyse locale prendrait pour la suite de la première (signalé le 2026-12-21).
     */
    private fun restarts(lines: List<Line>): Boolean {
        val steps = lines.indexOfFirst { LocalRecipeTextParser.isIngredientsHeading(it.text) }.takeIf { it >= 0 }
            ?.let { from -> (from + 1 until lines.size).firstOrNull { opensSteps(lines[it].text) } } ?: return false
        return lines.drop(steps + 1).filter { it.text.isNotEmpty() }
            .zipWithNext().any { (a, b) -> listOf(a, b).all { LocalRecipeTextParser.isIngredientLine(it.text) } }
    }

    private fun opensSteps(line: String): Boolean =
        LocalRecipeTextParser.isStepsHeading(line) || LocalRecipeTextParser.isNumbered(line)

    /**
     * Une nouvelle recette commence à une rubrique d'ingrédients qui suit des étapes, qu'elles soient
     * sous leur rubrique ou seulement numérotées.
     */
    private fun blocksOf(lines: List<Line>): List<Block> {
        val blocks = mutableListOf<Block>()
        var from = 0
        var stepsSeen = true
        lines.forEachIndexed { i, line ->
            when {
                opensSteps(line.text) -> if (blocks.isNotEmpty()) {
                    stepsSeen = true
                    from = i + 1
                }
                stepsSeen && LocalRecipeTextParser.isIngredientsHeading(line.text) -> {
                    blocks += Block(from, i)
                    stepsSeen = false
                }
            }
        }
        return blocks
    }

    /** Seule ligne qui ressemble à un titre avant les ingrédients ; null si aucune, ou plusieurs. */
    private fun titleOf(lines: List<Line>, block: Block): Int? = (block.from until block.heading).filter { i ->
        val previous = lines.getOrNull(i - 1)?.text.orEmpty()
        val opens = i == block.from || previous.isEmpty() || previous.last() in ".!?"
        opens && looksLikeTitle(lines[i].text)
    }.singleOrNull()

    private fun looksLikeTitle(line: String): Boolean = line.length in 1..MAX_TITLE &&
        line.last() !in ".!?;,:" && line.any { it.isLetter() } && !LIST_ITEM.containsMatchIn(line) &&
        !LocalRecipeTextParser.isDetail(line)

    private fun isPart(title: String): Boolean = PART.matches(plain(title))

    private fun plain(title: String): String = TextNormalization.lowerNoAccents(title).replace('’', '\'').trim()

    /** « exemple.fr · tarte aux pommes », faute de titre à côté du lien. */
    private fun nameOf(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val page = uri.path.orEmpty().trimEnd('/').substringAfterLast('/').substringBeforeLast('.')
            .replace(Regex("[-_+]+"), " ").trim()
        return listOf(uri.host.orEmpty().removePrefix("www."), page).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
