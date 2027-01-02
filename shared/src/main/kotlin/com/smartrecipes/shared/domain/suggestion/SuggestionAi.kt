package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Recette parmi lesquelles l'IA choisit ; [ref] : repère de la demande (« m3 », « c12 »). */
data class SuggestionCandidate(
    val ref: String,
    val title: String,
    val tags: List<String>,
    val minutes: Int?,
    val favorite: Boolean = false,
    val rating: Int? = null,
    val cookedCount: Int = 0,
    val daysSinceCooked: Long? = null,
    /** Recette de la Communauté, pas encore dans la bibliothèque. */
    val community: Boolean = false,
    /** Recette de la Communauté que l'utilisateur a déjà (même titre). */
    val owned: Boolean = false
) {
    companion object {
        fun of(ref: String, recipe: Recipe, state: UserRecipeState?, now: Instant) = SuggestionCandidate(
            ref = ref,
            title = recipe.title,
            tags = recipe.tags,
            minutes = CookAgain.minutes(recipe),
            favorite = state?.isFavorite == true,
            rating = state?.personalRating,
            cookedCount = recipe.cookedCount,
            daysSinceCooked = state?.lastCookedAt?.let { Duration.between(it, now).toDays() }
        )
    }
}

/** Ce que l'IA choisit : « Ce soir ? », les jours vides du planning, les rangées de la Communauté. */
enum class SuggestionKind { TONIGHT, WEEK, COMMUNITY }

/** Repas déjà prévu, pour que la semaine reste variée. */
data class PlannedDish(val day: LocalDate, val title: String)

data class SuggestionRequest(
    val kind: SuggestionKind,
    val date: LocalDate,
    val candidates: List<SuggestionCandidate>,
    /** Titres cuisinés ces derniers jours. */
    val recent: List<String>,
    /** WEEK : jours à remplir, repas déjà prévus autour, contenu de Mon frigo. */
    val days: List<LocalDate> = emptyList(),
    val planned: List<PlannedDish> = emptyList(),
    val fridge: List<String> = emptyList(),
    /** COMMUNITY : titres des recettes préférées. */
    val likes: List<String> = emptyList()
)

/** Recette choisie et pourquoi, en quelques mots ; [slot] : le jour (WEEK) ou la rangée (COMMUNITY). */
data class SuggestionPick(val ref: String, val reason: String, val slot: String? = null) {
    companion object {
        /** Rangées de la Communauté : « Pour vous », « Cette semaine ». */
        const val SLOT_YOU = "you"
        const val SLOT_WEEK = "week"
    }
}

/** Suggestions choisies par l'IA (Edge Function `suggest`). */
interface SuggestionAi {
    /** Choix dans l'ordre, ou null si l'IA n'a pas répondu (les règles locales prennent le relais). */
    suspend fun pick(request: SuggestionRequest): List<SuggestionPick>?
}
