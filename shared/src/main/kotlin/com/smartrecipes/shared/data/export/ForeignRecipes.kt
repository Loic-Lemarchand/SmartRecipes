package com.smartrecipes.shared.data.export

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** Recette lue dans le fichier d'une autre application, avant analyse. */
data class ForeignRecipe(
    val title: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val servings: String? = null,
    val source: String? = null,
    val notes: String? = null
) {
    /**
     * Texte structuré (titre, rubriques « Ingrédients » et « Préparation », étapes numérotées)
     * confié à l'import texte : l'analyse sur le téléphone le lit sans IA dans la plupart des cas.
     */
    fun toText(): String = buildString {
        appendLine(title)
        servings?.takeIf { it.isNotBlank() }?.let { appendLine("Pour $it") }
        source?.takeIf { it.isNotBlank() }?.let { appendLine("Source : $it") }
        appendLine()
        appendLine("Ingrédients")
        ingredients.forEach { appendLine("- $it") }
        appendLine()
        appendLine("Préparation")
        steps.forEachIndexed { i, step -> appendLine("${i + 1}. $step") }
        notes?.takeIf { it.isNotBlank() }?.let {
            appendLine()
            appendLine("Notes")
            appendLine(it.trim())
        }
    }.trim()
}

/**
 * Import depuis d'autres applications (2026-12-07, #12 de l'étude) : export Paprika
 * (`.paprikarecipes` : ZIP de recettes en JSON compressé, ou une `.paprikarecipe` seule) et
 * tableur CSV (une recette par ligne, colonnes reconnues par leur nom, `,` ou `;`). Pur.
 */
object ForeignRecipes {

    const val MAX_RECIPES = 1_000
    private const val MAX_ENTRY_BYTES = 8 * 1024 * 1024
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** Recettes trouvées dans [bytes] ; vide si le format n'est pas reconnu. */
    fun read(bytes: ByteArray): List<ForeignRecipe> = when {
        bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() -> paprikaArchive(bytes)
        bytes.size >= 2 && bytes[0] == GZIP_0 && bytes[1] == GZIP_1 -> listOfNotNull(paprika(gunzip(bytes)))
        else -> csv(bytes.toString(Charsets.UTF_8).removePrefix(BOM))
    }.take(MAX_RECIPES)

    private fun paprikaArchive(bytes: ByteArray): List<ForeignRecipe> {
        val result = mutableListOf<ForeignRecipe>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (result.size < MAX_RECIPES) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || !entry.name.endsWith(".paprikarecipe")) continue
                val raw = zip.readLimited()
                runCatching { paprika(gunzip(raw)) }.getOrNull()?.let(result::add)
            }
        }
        return result
    }

    private fun gunzip(bytes: ByteArray): String =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readLimited().toString(Charsets.UTF_8) }

    /** Lecture bornée (readNBytes n'existe qu'à partir d'Android 13). */
    private fun java.io.InputStream.readLimited(limit: Int = MAX_ENTRY_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (out.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** Une recette Paprika (JSON) : nom, ingrédients et instructions en lignes, portions, source, notes. */
    fun paprika(text: String): ForeignRecipe? {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val title = obj.string("name") ?: return null
        val ingredients = lines(obj.string("ingredients"))
        val steps = paragraphs(obj.string("directions"))
        if (ingredients.isEmpty() && steps.isEmpty()) return null
        return ForeignRecipe(
            title = title,
            ingredients = ingredients,
            steps = steps,
            servings = obj.string("servings"),
            source = obj.string("source_url") ?: obj.string("source"),
            notes = obj.string("notes")
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun lines(text: String?): List<String> =
        text.orEmpty().lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }

    /** Étapes : une par ligne, ou par paragraphe ; numéros d'origine retirés. */
    private fun paragraphs(text: String?): List<String> =
        lines(text).map { it.replace(LEADING_NUMBER, "") }.filter { it.isNotEmpty() }

    // --- CSV ---

    private val TITLE = setOf("title", "name", "nom", "titre", "recette", "recipe")
    private val INGREDIENTS = setOf("ingredients", "ingredient", "ingrédients", "ingrédient")
    private val STEPS = setOf(
        "directions",
        "instructions",
        "steps",
        "method",
        "preparation",
        "préparation",
        "etapes",
        "étapes"
    )
    private val SERVINGS = setOf("servings", "portions", "personnes", "yield", "parts")
    private val SOURCE = setOf("source", "url", "source_url", "lien", "link")
    private val NOTES = setOf("notes", "note", "commentaire", "comments")

    fun csv(text: String): List<ForeignRecipe> {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val separator = if (firstLine.count { it == ';' } > firstLine.count { it == ',' }) ';' else ','
        val rows = rows(text, separator)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return emptyList()
        fun column(names: Set<String>) = header.indexOfFirst { it in names }
        val title = column(TITLE)
        val ingredients = column(INGREDIENTS)
        val steps = column(STEPS)
        if (title < 0 || (ingredients < 0 && steps < 0)) return emptyList()
        val servings = column(SERVINGS)
        val source = column(SOURCE)
        val notes = column(NOTES)
        return rows.drop(1).mapNotNull { row ->
            fun cell(index: Int) = row.getOrNull(index)?.trim()?.takeIf { index >= 0 && it.isNotEmpty() }
            val name = cell(title) ?: return@mapNotNull null
            val ingredientLines = splitCell(cell(ingredients))
            val stepLines = splitCell(cell(steps)).map { it.replace(LEADING_NUMBER, "") }
            if (ingredientLines.isEmpty() && stepLines.isEmpty()) return@mapNotNull null
            ForeignRecipe(name, ingredientLines, stepLines, cell(servings), cell(source), cell(notes))
        }
    }

    /** Une cellule contient plusieurs lignes, ou des éléments séparés par « | ». */
    private fun splitCell(value: String?): List<String> =
        value.orEmpty().split('\n', '|').map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }

    /** Lignes CSV (guillemets doublés, retours à la ligne dans une cellule entre guillemets). */
    private fun rows(text: String, separator: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' -> quoted = !quoted
                !quoted && c == separator -> {
                    row.add(cell.toString())
                    cell.clear()
                }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row.add(cell.toString())
                    cell.clear()
                    if (row.any { it.isNotBlank() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        row.add(cell.toString())
        if (row.any { it.isNotBlank() }) rows.add(row)
        return rows
    }

    private val LEADING_NUMBER = Regex("^\\s*\\d{1,2}\\s*[.)\\-:]\\s*")
    private const val BUFFER = 16 * 1024
    private const val BOM = "\uFEFF"
    private const val GZIP_0 = 0x1f.toByte()
    private const val GZIP_1 = 0x8b.toByte()
}
