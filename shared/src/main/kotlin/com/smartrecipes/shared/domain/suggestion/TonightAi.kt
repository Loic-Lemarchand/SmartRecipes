package com.smartrecipes.shared.domain.suggestion

import java.time.LocalDate

/** Recette parmi lesquelles l'IA choisit ; [ref] : repère de la demande (« m3 », « c12 »). */
data class TonightCandidate(
    val ref: String,
    val title: String,
    val tags: List<String>,
    val minutes: Int?,
    val favorite: Boolean = false,
    val rating: Int? = null,
    val cookedCount: Int = 0,
    val daysSinceCooked: Long? = null,
    /** Recette de la Communauté, pas encore dans la bibliothèque. */
    val community: Boolean = false
)

/** Recette choisie pour ce soir, et pourquoi en quelques mots. */
data class TonightPick(val ref: String, val reason: String)

/** « Ce soir ? » choisi par l'IA (Edge Function `tonight`). */
interface TonightAi {
    /** Choix dans l'ordre, ou null si l'IA n'a pas répondu (les règles locales prennent le relais). */
    suspend fun pick(date: LocalDate, candidates: List<TonightCandidate>, recent: List<String>): List<TonightPick>?
}
