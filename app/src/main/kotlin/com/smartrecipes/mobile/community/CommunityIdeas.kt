package com.smartrecipes.mobile.community

import android.content.Context
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.planning.WeekPlan
import com.smartrecipes.mobile.safety.BlockedAuthors
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.community.SearchFilters
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.suggestion.CookAgain
import com.smartrecipes.shared.domain.suggestion.SuggestionAi
import com.smartrecipes.shared.domain.suggestion.SuggestionCandidate
import com.smartrecipes.shared.domain.suggestion.SuggestionKind
import com.smartrecipes.shared.domain.suggestion.SuggestionPick
import com.smartrecipes.shared.domain.suggestion.SuggestionRequest
import com.smartrecipes.shared.domain.suggestion.Tastes
import com.smartrecipes.shared.domain.suggestion.TonightRules
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.i18n.AppLocale
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SavedCommunityPick(val variantId: String, val reason: String)

/** Choix de l'IA pour la semaine du lundi [week] ; rangées vides : essai raté, à refaire plus tard. */
@Serializable
data class SavedCommunityPicks(
    val week: String,
    val user: String,
    val locale: String,
    val at: Long,
    val forYou: List<SavedCommunityPick>,
    val thisWeek: List<SavedCommunityPick>
) {
    val isEmpty: Boolean get() = forYou.isEmpty() && thisWeek.isEmpty()
}

/** Une recette de la Communauté choisie par l'IA, et pourquoi. */
data class CommunityIdea(val card: CommunityCard, val reason: String)

/** « Pour vous » et « Cette semaine » choisis par l'IA ; une rangée vide garde la sélection du serveur. */
data class CommunityPicks(val forYou: List<CommunityIdea>, val thisWeek: List<CommunityIdea>)

/** Règles autour du choix de l'IA dans la Communauté (mêmes que `web/shared/tonight.ts`). Pur. */
object CommunityPicker {
    const val MAX_CANDIDATES = 60
    private const val RETRY_MS = 3_600_000L

    /** Faut-il demander à l'IA ? Une fois par semaine, par compte et par langue ; un échec attend une heure. */
    fun needsPick(
        saved: SavedCommunityPicks?,
        week: LocalDate,
        user: String,
        locale: String,
        now: Instant
    ): Boolean = when {
        saved == null || saved.week != week.toString() || saved.user != user || saved.locale != locale -> true
        else -> saved.isEmpty && now.toEpochMilli() - saved.at >= RETRY_MS
    }

    /**
     * Recettes envoyées à l'IA : de saison, pas de fête une semaine ordinaire, régimes du foyer garantis, une
     * fois chaque plat ; celles qu'on a déjà à la fin.
     */
    fun candidates(
        cards: List<CommunityCard>,
        library: List<Recipe>,
        household: Set<DietFlag>,
        week: LocalDate
    ): List<CommunityCard> {
        val own = ownTitles(library)
        val festive = days(week).any(TonightRules::isFestiveEvening)
        return cards
            .filter {
                (festive || !TonightRules.isFestive(it.title, it.tags)) && TonightRules.inSeason(it.tags, week) &&
                    TonightRules.tagsGuarantee(it.tags, household)
            }
            .distinctBy { TagVocabulary.key(it.title) }
            .sortedBy { TagVocabulary.key(it.title) in own }
            .take(MAX_CANDIDATES)
    }

    fun request(
        candidates: List<CommunityCard>,
        library: List<Recipe>,
        likes: List<String>,
        recent: List<String>,
        week: LocalDate
    ): SuggestionRequest {
        val own = ownTitles(library)
        return SuggestionRequest(
            kind = SuggestionKind.COMMUNITY,
            date = week,
            candidates = candidates.mapIndexed { i, card ->
                SuggestionCandidate(
                    ref = "c$i",
                    title = card.title,
                    tags = card.tags,
                    minutes = card.totalTimeMin,
                    owned = TagVocabulary.key(card.title) in own
                )
            },
            recent = recent,
            likes = likes
        )
    }

    /** Réponse de l'IA pour une rangée ; « Cette semaine » ne garde que des plats faisables un de ces soirs. */
    fun row(
        picks: List<SuggestionPick>,
        slot: String,
        candidates: List<CommunityCard>,
        week: LocalDate
    ): List<SavedCommunityPick> = picks.filter { it.slot == slot }.mapNotNull { pick ->
        candidates.getOrNull(pick.ref.drop(1).toIntOrNull() ?: -1)
            ?.takeIf { slot != SuggestionPick.SLOT_WEEK || isDinner(it, week) }
            ?.let { SavedCommunityPick(it.variantId.toString(), pick.reason) }
    }

    /** Choix encore visibles : une recette retirée de la Communauté ou d'un auteur masqué disparaît. */
    fun show(saved: SavedCommunityPicks, cards: List<CommunityCard>): CommunityPicks {
        val byId = cards.associateBy { it.variantId.toString() }
        fun ideas(row: List<SavedCommunityPick>) = row.mapNotNull { pick ->
            byId[pick.variantId]?.let { CommunityIdea(it, pick.reason) }
        }
        return CommunityPicks(ideas(saved.forYou), ideas(saved.thisWeek))
    }

    private fun isDinner(card: CommunityCard, week: LocalDate): Boolean = TonightRules.isTaggedMainDish(card.tags) &&
        days(week).any { TonightRules.suits(card.title, card.tags, card.totalTimeMin, it) }

    private fun days(week: LocalDate): List<LocalDate> = (0L..6L).map(week::plusDays)

    private fun ownTitles(library: List<Recipe>): Set<String> = library.mapTo(mutableSetOf(), CookAgain::titleKey)
}

/**
 * Suggestions de la Communauté choisies par l'IA (2027-01-01), une fois par semaine, d'après les recettes
 * de l'utilisateur et la saison. Seulement avec l'IA avancée ; sinon la sélection du serveur reste.
 */
@Singleton
class CommunityIdeas @Inject constructor(
    @ApplicationContext context: Context,
    private val ai: SuggestionAi,
    private val aiMode: AiMode,
    private val community: CommunityRepository,
    private val blocked: BlockedAuthors,
    private val currentUser: CurrentUserProvider,
    private val observeLibrary: ObserveLibrary,
    private val userStates: UserStateRepository,
    private val preferences: PreferencesRepository
) {
    private val prefs = context.getSharedPreferences("community_ideas", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var saved: SavedCommunityPicks? = prefs.getString(KEY, null)?.let { text ->
        runCatching { json.decodeFromString(SavedCommunityPicks.serializer(), text) }.getOrNull()
    }

    /** Choix de la semaine, demandé à l'IA s'il n'est pas encore fait ; null sans IA avancée ou sans réponse. */
    suspend fun picks(): CommunityPicks? = mutex.withLock {
        if (!aiMode.heavyAiNow()) return@withLock null
        val user = currentUser.currentUserId()?.toString() ?: return@withLock null
        val cards = try {
            blocked.filter(community.search(SearchFilters(), limit = SEARCH_LIMIT))
        } catch (_: CommunityException) {
            return@withLock null
        }
        val now = Instant.now()
        val week = WeekPlan.mondayOf(LocalDate.now())
        val locale = AppLocale.contentLanguage()
        if (CommunityPicker.needsPick(saved, week, user, locale, now)) {
            val library = observeLibrary().first()
            val household = preferences.observePreferences().first().dietFlags
            val candidates = CommunityPicker.candidates(cards, library, household, week)
            val picks = if (candidates.size < MIN_CANDIDATES) emptyList() else ask(candidates, library, week, now)
            val forYou = CommunityPicker.row(picks, SuggestionPick.SLOT_YOU, candidates, week)
            val thisWeek = CommunityPicker.row(picks, SuggestionPick.SLOT_WEEK, candidates, week)
            save(SavedCommunityPicks(week.toString(), user, locale, now.toEpochMilli(), forYou, thisWeek))
        }
        saved?.takeUnless { it.isEmpty }?.let { CommunityPicker.show(it, cards) }
    }

    private suspend fun ask(
        candidates: List<CommunityCard>,
        library: List<Recipe>,
        week: LocalDate,
        now: Instant
    ): List<SuggestionPick> {
        val states = userStates.observeAll().first()
        val likes = Tastes.likes(library, states)
        val recent = Tastes.recent(library, states, now)
        return ai.pick(CommunityPicker.request(candidates, library, likes, recent, week)).orEmpty()
    }

    private fun save(value: SavedCommunityPicks) {
        saved = value
        prefs.edit().putString(KEY, json.encodeToString(SavedCommunityPicks.serializer(), value)).apply()
    }

    private companion object {
        const val KEY = "picks"
        const val SEARCH_LIMIT = 100
        const val MIN_CANDIDATES = 4
    }
}
