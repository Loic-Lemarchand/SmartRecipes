package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.PlannedDishDto
import com.smartrecipes.shared.data.remote.dto.SuggestCandidateDto
import com.smartrecipes.shared.data.remote.dto.SuggestRequestDto
import com.smartrecipes.shared.domain.suggestion.SuggestionAi
import com.smartrecipes.shared.domain.suggestion.SuggestionPick
import com.smartrecipes.shared.domain.suggestion.SuggestionRequest

/** Suggestions par la fonction `suggest` : titres, étiquettes et habitudes seulement. */
class FunctionsSuggestionAi(
    private val functions: FunctionsDataSource,
    private val locale: () -> String = { "fr" }
) : SuggestionAi {

    override suspend fun pick(request: SuggestionRequest): List<SuggestionPick>? {
        val picks = functions.suggest(body(request, locale()))?.picks.orEmpty()
        return picks.map { SuggestionPick(it.ref, it.reason, it.slot) }.takeIf { it.isNotEmpty() }
    }

    companion object {
        /** Limites du serveur (suggest/suggest.ts). */
        const val MAX_CANDIDATES = 60
        private const val MAX_RECENT = 15
        private const val MAX_LIKES = 20
        private const val MAX_PLANNED = 30
        private const val MAX_FRIDGE = 40
        private const val MAX_FRIDGE_ITEM = 60
        private const val MAX_TITLE = 120
        private const val MAX_TAGS = 10
        private const val MAX_TAG = 40
        private const val MAX_COUNT = 1_000
        private const val MAX_DAYS = 10_000L

        fun body(request: SuggestionRequest, locale: String) = SuggestRequestDto(
            kind = request.kind.name.lowercase(),
            date = request.date.toString(),
            candidates = request.candidates.filter { it.title.isNotBlank() }.take(MAX_CANDIDATES).map {
                SuggestCandidateDto(
                    ref = it.ref,
                    title = it.title.trim().take(MAX_TITLE),
                    tags = it.tags.take(MAX_TAGS).map { tag -> tag.take(MAX_TAG) },
                    minutes = it.minutes?.takeIf { m -> m > 0 },
                    favorite = it.favorite,
                    rating = it.rating?.takeIf { r -> r in 1..5 },
                    cookedCount = it.cookedCount.coerceIn(0, MAX_COUNT),
                    daysSinceCooked = it.daysSinceCooked?.coerceIn(0, MAX_DAYS)?.toInt(),
                    community = it.community,
                    owned = it.owned
                )
            },
            recent = texts(request.recent, MAX_RECENT, MAX_TITLE),
            days = request.days.map { it.toString() },
            planned = request.planned.filter { it.title.isNotBlank() }.take(MAX_PLANNED)
                .map { PlannedDishDto(it.day.toString(), it.title.trim().take(MAX_TITLE)) },
            fridge = texts(request.fridge, MAX_FRIDGE, MAX_FRIDGE_ITEM),
            likes = texts(request.likes, MAX_LIKES, MAX_TITLE),
            locale = locale
        )

        private fun texts(list: List<String>, count: Int, length: Int): List<String> =
            list.filter { it.isNotBlank() }.take(count).map { it.trim().take(length) }
    }
}
