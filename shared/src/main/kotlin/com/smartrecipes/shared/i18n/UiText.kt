package com.smartrecipes.shared.i18n

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * Texte destiné à l'utilisateur, produit hors de l'interface (ViewModel, worker, logique partagée) :
 * une ressource traduite et ses arguments, résolue au moment de l'affichage dans la langue courante.
 * [Raw] : texte déjà dans la bonne langue (contenu de l'utilisateur, réponse de l'IA).
 */
sealed interface UiText {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText
    data class Plural(@PluralsRes val id: Int, val count: Int, val args: List<Any> = listOf(count)) : UiText
    data class Raw(val text: String) : UiText

    /** Parties jointes (« 45 min · 4 pers. »). */
    data class Joined(val parts: List<UiText>, val separator: String = " · ") : UiText

    // Les ressources Android prennent leurs arguments en vararg.
    @Suppress("SpreadOperator")
    fun resolve(context: Context): String = when (this) {
        is Res -> context.getString(id, *args.resolved(context))
        is Plural -> context.resources.getQuantityString(id, count, *args.resolved(context))
        is Raw -> text
        is Joined -> parts.joinToString(separator) { it.resolve(context) }
    }

    companion object {
        fun of(@StringRes id: Int, vararg args: Any): UiText = Res(id, args.toList())
    }
}

/** Les arguments peuvent eux-mêmes être des [UiText] (message composé). */
private fun List<Any>.resolved(context: Context): Array<Any> =
    map { if (it is UiText) it.resolve(context) else it }.toTypedArray()
