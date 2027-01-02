package com.smartrecipes.mobile.planning

import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.suggestion.PlannedDish
import com.smartrecipes.shared.domain.suggestion.SuggestionAi
import com.smartrecipes.shared.domain.suggestion.SuggestionCandidate
import com.smartrecipes.shared.domain.suggestion.SuggestionKind
import com.smartrecipes.shared.domain.suggestion.SuggestionPick
import com.smartrecipes.shared.domain.suggestion.SuggestionRequest
import com.smartrecipes.shared.domain.suggestion.Tastes
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.withTimeoutOrNull

/**
 * « Proposer la semaine » choisie par l'IA (2027-01-01) : un plat par jour vide, parmi ceux que les règles
 * acceptent. Seulement avec l'IA avancée ; sans réponse, aucun choix et les règles remplissent tout.
 */
class WeekIdeas @Inject constructor(private val ai: SuggestionAi, private val aiMode: AiMode) {

    suspend fun pick(
        candidates: List<Recipe>,
        library: List<Recipe>,
        states: List<UserRecipeState>,
        days: List<LocalDate>,
        planned: List<PlannedDish>,
        fridge: List<String>,
        now: Instant,
        today: LocalDate
    ): Map<LocalDate, RecipeId> {
        if (candidates.size < MIN_CANDIDATES || !aiMode.heavyAiNow()) return emptyMap()
        val stateOf = states.associateBy { it.recipeId }
        val request = SuggestionRequest(
            kind = SuggestionKind.WEEK,
            date = today,
            candidates = candidates.mapIndexed { i, recipe ->
                SuggestionCandidate.of("m$i", recipe, stateOf[recipe.id], now)
            },
            recent = Tastes.recent(library, states, now),
            days = days,
            planned = planned,
            fridge = fridge
        )
        return withTimeoutOrNull(TIMEOUT_MS) { ai.pick(request) }?.let { chosen(it, candidates, days) }.orEmpty()
    }

    companion object {
        private const val MIN_CANDIDATES = 2

        /** On attend devant l'écran : au-delà, les règles. */
        private const val TIMEOUT_MS = 25_000L

        /** Réponse de l'IA → recette de chaque jour ; un repère ou un jour inconnu est ignoré. */
        fun chosen(
            picks: List<SuggestionPick>,
            candidates: List<Recipe>,
            days: List<LocalDate>
        ): Map<LocalDate, RecipeId> = days.mapNotNull { day ->
            val ref = picks.firstOrNull { it.slot == day.toString() }?.ref
            candidates.getOrNull(ref?.drop(1)?.toIntOrNull() ?: -1)?.let { day to it.id }
        }.toMap()
    }
}
