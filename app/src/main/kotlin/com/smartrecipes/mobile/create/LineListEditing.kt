package com.smartrecipes.mobile.create

import java.util.UUID

/**
 * Ligne d'une liste éditable (ingrédients ou étapes). [sourceId] relie la ligne à l'ingrédient ou
 * à l'étape d'origine lors d'une modification, pour conserver son identifiant.
 */
data class EditorLine(
    val text: String,
    val sourceId: UUID? = null,
    val key: String = UUID.randomUUID().toString()
) {
    /** Titre de section (« Pâte : ») : se termine par deux-points. */
    val isHeader: Boolean get() = isHeaderText(text)

    companion object {
        fun isHeaderText(text: String): Boolean = text.trim().let { it.length > 1 && it.endsWith(":") }
    }
}

/**
 * Édition d'une liste de lignes, commune à la saisie manuelle et au collage (Flavorish-like) :
 * un texte collé de plusieurs lignes devient plusieurs lignes, puces et numéros retirés.
 */
object LineListEditing {

    private val BULLET = Regex("^[-–—•*·▪●]\\s*")
    private val NUMBERING = Regex("^(?:(?:étape|etape|step)\\s*)?\\d{1,2}\\s*[.)\\-–:]\\s+", RegexOption.IGNORE_CASE)

    /** Découpe un texte saisi ou collé en lignes propres (vides ignorées). */
    fun split(raw: String, stripNumbering: Boolean): List<String> = raw.lines()
        .map { line ->
            var t = line.trim().replace(BULLET, "")
            if (stripNumbering) t = t.replace(NUMBERING, "")
            t.trim()
        }
        .filter { it.isNotEmpty() }

    /** Ajoute en fin de liste les lignes de [raw]. */
    fun add(lines: List<EditorLine>, raw: String, stripNumbering: Boolean): List<EditorLine> =
        lines + split(raw, stripNumbering).map { EditorLine(it) }

    /**
     * Modifie la ligne [index]. Un retour à la ligne (Entrée ou collage) la découpe : la première
     * partie garde l'identité de la ligne, les suivantes sont insérées après elle.
     */
    fun update(lines: List<EditorLine>, index: Int, text: String, stripNumbering: Boolean): List<EditorLine> {
        if (index !in lines.indices) return lines
        if ('\n' !in text) return lines.toMutableList().also { it[index] = it[index].copy(text = text) }
        val parts = split(text, stripNumbering)
        val head = lines[index].copy(text = parts.firstOrNull().orEmpty())
        return lines.take(index) + head + parts.drop(1).map { EditorLine(it) } + lines.drop(index + 1)
    }

    fun remove(lines: List<EditorLine>, index: Int): List<EditorLine> =
        if (index in lines.indices) lines.filterIndexed { i, _ -> i != index } else lines

    fun move(lines: List<EditorLine>, from: Int, to: Int): List<EditorLine> {
        if (from !in lines.indices || to !in lines.indices || from == to) return lines
        return lines.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Lignes à enregistrer : sans les lignes vides (une ligne vidée est supprimée). */
    fun cleaned(lines: List<EditorLine>): List<EditorLine> =
        lines.map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }
}
