package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.TonightCandidateDto
import com.smartrecipes.shared.data.remote.dto.TonightRequestDto
import com.smartrecipes.shared.domain.suggestion.TonightAi
import com.smartrecipes.shared.domain.suggestion.TonightCandidate
import com.smartrecipes.shared.domain.suggestion.TonightPick
import java.time.LocalDate

/** Choix de « Ce soir ? » par la fonction `tonight` : titres, étiquettes et habitudes seulement. */
class FunctionsTonightAi(
    private val functions: FunctionsDataSource,
    private val locale: () -> String = { "fr" }
) : TonightAi {

    override suspend fun pick(
        date: LocalDate,
        candidates: List<TonightCandidate>,
        recent: List<String>
    ): List<TonightPick>? = functions.tonight(request(date, candidates, recent, locale()))
        ?.picks
        ?.map { TonightPick(it.ref, it.reason) }
        ?.takeIf { it.isNotEmpty() }

    companion object {
        // Limites du serveur (tonight/tonight.ts).
        private const val MAX_CANDIDATES = 60
        private const val MAX_RECENT = 15
        private const val MAX_TITLE = 120
        private const val MAX_TAGS = 10
        private const val MAX_TAG = 40
        private const val MAX_COUNT = 1_000

        fun request(date: LocalDate, candidates: List<TonightCandidate>, recent: List<String>, locale: String) =
            TonightRequestDto(
                date = date.toString(),
                candidates = candidates.filter { it.title.isNotBlank() }.take(MAX_CANDIDATES).map {
                    TonightCandidateDto(
                        ref = it.ref,
                        title = it.title.trim().take(MAX_TITLE),
                        tags = it.tags.take(MAX_TAGS).map { tag -> tag.take(MAX_TAG) },
                        minutes = it.minutes?.takeIf { m -> m > 0 },
                        favorite = it.favorite,
                        rating = it.rating?.takeIf { r -> r in 1..5 },
                        cookedCount = it.cookedCount.coerceIn(0, MAX_COUNT),
                        daysSinceCooked = it.daysSinceCooked?.coerceIn(0, 10_000)?.toInt(),
                        community = it.community
                    )
                },
                recent = recent.filter { it.isNotBlank() }.take(MAX_RECENT).map { it.trim().take(MAX_TITLE) },
                locale = locale
            )
    }
}
