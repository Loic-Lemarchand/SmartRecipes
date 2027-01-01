package com.smartrecipes.mobile.library

import android.content.Context
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.safety.BlockedAuthors
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.community.SearchFilters
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.suggestion.CookAgain
import com.smartrecipes.shared.domain.suggestion.CookAgainSuggestion
import com.smartrecipes.shared.domain.suggestion.TonightAi
import com.smartrecipes.shared.domain.suggestion.TonightCandidate
import com.smartrecipes.shared.domain.suggestion.TonightPick
import com.smartrecipes.shared.domain.suggestion.TonightRules
import com.smartrecipes.shared.i18n.AppLocale
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Recette de la Communauté gardée pour la journée : de quoi dessiner sa carte sans réseau. */
@Serializable
data class SavedCommunityDish(
    val variantId: String,
    val title: String,
    val imagePath: String?,
    val tags: List<String>,
    val author: String? = null
)

/** Une idée choisie par l'IA : une recette de la bibliothèque, ou un plat de la Communauté. */
@Serializable
data class SavedIdea(val reason: String, val recipeId: String? = null, val dish: SavedCommunityDish? = null)

/** Choix de l'IA pour [day] ; [ideas] vide : essai raté, à refaire plus tard. */
@Serializable
data class SavedTonight(val day: String, val user: String, val locale: String, val at: Long, val ideas: List<SavedIdea>)

/** Ce que montre une carte « Ce soir ? » ; [reason] null : choisie par les règles, sans l'IA. */
data class TonightIdea(
    val suggestion: CookAgainSuggestion? = null,
    val dish: SavedCommunityDish? = null,
    val reason: String? = null
) {
    val key: String get() = suggestion?.recipe?.id?.toString() ?: "community:${dish?.variantId}"
}

/** Règles de « Ce soir ? » autour du choix de l'IA (mêmes que `web/shared/tonight.ts`). Pur. */
object TonightList {
    const val MAX_LIBRARY = 36
    const val MAX_COMMUNITY = 24

    /** En dessous, les règles seules suffisent. */
    const val MIN_IDEAS = 3
    private const val RETRY_MS = 3_600_000L

    /** Faut-il demander à l'IA ? Une fois par jour, par compte et par langue ; un échec attend une heure. */
    fun needsPick(saved: SavedTonight?, day: LocalDate, user: String, locale: String, now: Instant): Boolean = when {
        saved == null || saved.day != day.toString() || saved.user != user || saved.locale != locale -> true
        else -> saved.ideas.isEmpty() && now.toEpochMilli() - saved.at >= RETRY_MS
    }

    /** Plats de la Communauté qui conviennent à ce soir et qu'on n'a pas déjà (même titre). */
    fun community(
        cards: List<CommunityCard>,
        library: List<Recipe>,
        household: Set<DietFlag>,
        day: LocalDate
    ): List<CommunityCard> {
        val seen = library.mapTo(mutableSetOf(), CookAgain::titleKey)
        return cards.filter {
            TonightRules.isTaggedMainDish(it.tags) && TonightRules.suits(it.title, it.tags, it.totalTimeMin, day) &&
                TonightRules.tagsGuarantee(it.tags, household) && seen.add(TagVocabulary.key(it.title))
        }.take(MAX_COMMUNITY)
    }

    fun candidates(
        library: List<CookAgainSuggestion>,
        states: List<UserRecipeState>,
        community: List<CommunityCard>
    ): List<TonightCandidate> {
        val ratings = states.associate { it.recipeId to it.personalRating }
        return library.mapIndexed { i, s ->
            TonightCandidate(
                ref = "m$i",
                title = s.recipe.title,
                tags = s.recipe.tags,
                minutes = CookAgain.minutes(s.recipe),
                favorite = states.any { it.recipeId == s.recipe.id && it.isFavorite },
                rating = ratings[s.recipe.id],
                cookedCount = s.recipe.cookedCount,
                daysSinceCooked = s.daysSinceCooked
            )
        } + community.mapIndexed { i, c ->
            TonightCandidate(ref = "c$i", title = c.title, tags = c.tags, minutes = c.totalTimeMin, community = true)
        }
    }

    /** Réponse de l'IA → idées à garder ; un repère inconnu est ignoré. */
    fun ideas(
        picks: List<TonightPick>,
        library: List<CookAgainSuggestion>,
        community: List<CommunityCard>
    ): List<SavedIdea> = picks.mapNotNull { pick ->
        val index = pick.ref.drop(1).toIntOrNull() ?: return@mapNotNull null
        when (pick.ref.first()) {
            'm' -> library.getOrNull(index)?.let { SavedIdea(pick.reason, recipeId = it.recipe.id.toString()) }
            'c' -> community.getOrNull(index)?.let {
                val image = it.thumbPath ?: it.imagePath
                val dish = SavedCommunityDish(it.variantId.toString(), it.title, image, it.tags, it.authorPseudo)
                SavedIdea(pick.reason, dish = dish)
            }
            else -> null
        }
    }

    /**
     * Le choix de l'IA du jour, moins ce qui ne convient plus (recette supprimée, cuisinée, épinglée,
     * ajoutée depuis la Communauté) ; s'il en reste trop peu, les règles seules ([CookAgain]).
     * [pinned] : recettes déjà montrées dans « À faire ». [user] null : session pas encore relue au démarrage.
     */
    fun of(
        saved: SavedTonight?,
        user: String?,
        library: List<Recipe>,
        states: List<UserRecipeState>,
        household: Set<DietFlag>,
        now: Instant,
        today: LocalDate,
        pinned: List<Recipe> = emptyList()
    ): List<TonightIdea> {
        val others = withoutPinned(library, pinned)
        val todays = saved?.takeIf { it.day == today.toString() && (user == null || it.user == user) }
        if (todays != null) {
            val byId = CookAgain.candidates(others, states, now, today, household)
                .associateBy { it.recipe.id.toString() }
            val own = library.mapTo(mutableSetOf(), CookAgain::titleKey)
            val chosen = todays.ideas.mapNotNull { idea ->
                val dish = idea.dish?.takeIf {
                    TagVocabulary.key(it.title) !in own && TonightRules.tagsGuarantee(it.tags, household)
                }
                when {
                    dish != null -> TonightIdea(dish = dish, reason = idea.reason)
                    else -> byId[idea.recipeId]?.let { TonightIdea(suggestion = it, reason = idea.reason) }
                }
            }
            if (chosen.size >= MIN_IDEAS) return chosen
        }
        return CookAgain.suggest(others, states, now, today, household = household).map { TonightIdea(suggestion = it) }
    }

    /** Sans les recettes épinglées ni leurs copies. */
    fun withoutPinned(library: List<Recipe>, pinned: List<Recipe>): List<Recipe> {
        val titles = pinned.mapTo(mutableSetOf(), CookAgain::titleKey)
        return library.filter { CookAgain.titleKey(it) !in titles }
    }
}

/**
 * « Ce soir ? » choisi par l'IA (2027-01-01) : une fois par jour, dans la bibliothèque et la Communauté,
 * parmi ce que les règles acceptent ([TonightRules]). Gardé sur l'appareil pour la journée. Seulement
 * avec l'IA avancée (compte connecté, réglage activé) ; sinon les règles seules.
 */
@Singleton
class TonightIdeas @Inject constructor(
    @ApplicationContext context: Context,
    private val ai: TonightAi,
    private val aiMode: AiMode,
    private val community: CommunityRepository,
    private val blocked: BlockedAuthors,
    private val currentUser: CurrentUserProvider
) {
    private val prefs = context.getSharedPreferences("tonight", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val _saved = MutableStateFlow(load())
    val saved: StateFlow<SavedTonight?> = _saved.asStateFlow()

    fun user(): String? = currentUser.currentUserId()?.toString()

    /** Demande le choix du jour s'il n'est pas déjà fait ; sans effet sinon. */
    suspend fun refresh(
        library: List<Recipe>,
        states: List<UserRecipeState>,
        household: Set<DietFlag>,
        pinned: List<Recipe>
    ) = mutex.withLock {
        val now = Instant.now()
        val today = LocalDate.now()
        val locale = AppLocale.contentLanguage()
        if (library.isEmpty() || !aiMode.heavyAiNow()) return@withLock
        val user = user() ?: return@withLock
        if (!TonightList.needsPick(_saved.value, today, user, locale, now)) return@withLock

        val others = TonightList.withoutPinned(library, pinned)
        val own = CookAgain.candidates(others, states, now, today, household).take(TonightList.MAX_LIBRARY)
        val dishes = TonightList.community(communityCards(), library, household, today)
        val candidates = TonightList.candidates(own, states, dishes)
        val picks = if (candidates.size < TonightList.MIN_IDEAS) {
            emptyList()
        } else {
            ai.pick(today, candidates, recentTitles(library, states, now)).orEmpty()
        }
        val ideas = TonightList.ideas(picks, own, dishes)
        save(SavedTonight(today.toString(), user, locale, now.toEpochMilli(), ideas))
    }

    private fun load(): SavedTonight? = prefs.getString(KEY, null)?.let { text ->
        runCatching { json.decodeFromString(SavedTonight.serializer(), text) }.getOrNull()
    }

    private suspend fun communityCards(): List<CommunityCard> {
        if (!FeatureFlags.COMMUNITY_IN_APP) return emptyList()
        return try {
            blocked.filter(community.search(SearchFilters(), limit = COMMUNITY_LIMIT))
        } catch (_: CommunityException) {
            emptyList()
        }
    }

    private fun recentTitles(library: List<Recipe>, states: List<UserRecipeState>, now: Instant): List<String> {
        val titles = library.associate { it.id to it.title }
        return states
            .filter { s -> s.lastCookedAt?.let { Duration.between(it, now).toDays() < RECENT_DAYS } == true }
            .sortedByDescending { it.lastCookedAt }
            .mapNotNull { titles[it.recipeId] }
    }

    private fun save(value: SavedTonight) {
        _saved.value = value
        prefs.edit().putString(KEY, json.encodeToString(SavedTonight.serializer(), value)).apply()
    }

    private companion object {
        const val KEY = "picks"
        const val COMMUNITY_LIMIT = 100
        const val RECENT_DAYS = 7L
    }
}
