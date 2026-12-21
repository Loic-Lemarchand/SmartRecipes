package com.smartrecipes.shared.domain.model

import kotlinx.serialization.Serializable

/**
 * Une des recettes trouvées dans une même source (page de liste, livre ou message collé, photos),
 * proposée dans le menu de choix. Une fois cochée, elle devient un import à part : page [url],
 * passage [start]..[end] du texte, [images] concernées (numéros à partir de 0), ou, sans aucune de
 * ces précisions, la même source dont on ne garde que la recette [title].
 */
@Serializable
data class RecipeChoice(
    val title: String,
    val url: String? = null,
    val start: Int? = null,
    val end: Int? = null,
    val images: List<Int>? = null
) {
    /** Passage de cette recette dans [text], titre compris ; null s'il n'est pas connu. */
    fun passage(text: String): String? {
        val from = start?.takeIf { it in 0..text.length } ?: return null
        val to = end?.takeIf { it in from..text.length } ?: return null
        val passage = text.substring(from, to).trim()
        return when {
            passage.isEmpty() -> null
            passage.take(TITLE_WINDOW).contains(title, ignoreCase = true) -> passage
            else -> "$title\n$passage"
        }
    }

    private companion object {
        const val TITLE_WINDOW = 300
    }
}

/** Lecture d'une source : une recette, ou plusieurs parmi lesquelles choisir. */
sealed interface ImportReading {
    data class One(val draft: ImportDraft) : ImportReading

    /** [sourceText] : texte auquel se rapportent les passages (lu sur des photos, par exemple). */
    data class Several(val choices: List<RecipeChoice>, val sourceText: String? = null) : ImportReading
}
