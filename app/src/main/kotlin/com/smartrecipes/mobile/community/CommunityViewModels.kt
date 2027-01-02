package com.smartrecipes.mobile.community

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.auth.AccountPrompt
import com.smartrecipes.mobile.detail.VariantsUi
import com.smartrecipes.mobile.safety.AiReport
import com.smartrecipes.mobile.safety.BlockedAuthors
import com.smartrecipes.mobile.safety.SafetyRepository
import com.smartrecipes.shared.domain.community.AdminReport
import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityMe
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.community.DiscoverFeed
import com.smartrecipes.shared.domain.community.PublicRecipe
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.ReportReason
import com.smartrecipes.shared.domain.community.ReviewItem
import com.smartrecipes.shared.domain.community.SearchFilters
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Rechercher : sans recherche ni filtre, les catégories ; sinon les résultats. */
data class SearchUi(
    val filters: SearchFilters = SearchFilters(),
    val loading: Boolean = false,
    val categories: List<CategoryRow>? = null,
    val results: List<CommunityCard>? = null,
    val error: UiText? = null
)

data class DiscoverUi(
    val loading: Boolean = false,
    val feed: DiscoverFeed? = null,
    /** « Pour vous » et « Cette semaine » choisis par l'IA ; null : la sélection du serveur. */
    val picks: CommunityPicks? = null,
    val me: CommunityMe? = null,
    val error: UiText? = null
)

/**
 * Onglet Communauté (community.md §4). Refonte du 2026-12-19 : un seul fil au lieu de deux onglets ;
 * sans recherche ni filtre, la sélection (Découvrir) puis les catégories ; sinon les résultats.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class CommunityViewModel @Inject constructor(
    private val community: CommunityRepository,
    private val blocked: BlockedAuthors,
    private val ideas: CommunityIdeas,
    observeLibrary: ObserveLibrary
) : ViewModel() {

    /** Mes recettes, pour « Publier une recette » depuis l'onglet (revue du 2026-12-19). */
    val myRecipes: StateFlow<List<Recipe>> = observeLibrary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private val _search = MutableStateFlow(SearchUi())
    val search: StateFlow<SearchUi> = _search.asStateFlow()

    private val _discover = MutableStateFlow(DiscoverUi())
    val discover: StateFlow<DiscoverUi> = _discover.asStateFlow()

    /** Texte tapé (la recherche part après une courte pause). */
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private var searchJob: Job? = null

    init {
        _query.drop(1).debounce(QUERY_DEBOUNCE_MILLIS).distinctUntilChanged()
            .onEach { q -> updateFilters { it.copy(query = q.trim().ifEmpty { null }) } }
            .launchIn(viewModelScope)
        runSearch()
        loadDiscover()
    }

    fun setQuery(text: String) {
        _query.value = text
    }

    fun setTag(tag: String?) = updateFilters { it.copy(tag = tag) }

    fun setMaxMinutes(minutes: Int?) = updateFilters { it.copy(maxMinutes = minutes) }

    fun setDifficulty(difficulty: String?) = updateFilters { it.copy(difficulty = difficulty) }

    fun setMinStars(stars: Double?) = updateFilters { it.copy(minStars = stars) }

    fun setIncludeUnverified(include: Boolean) = updateFilters { it.copy(includeUnverified = include) }

    fun clearFilters() {
        _query.value = ""
        updateFilters { SearchFilters(includeUnverified = it.includeUnverified) }
    }

    fun refresh() {
        runSearch()
        loadDiscover()
    }

    private fun updateFilters(change: (SearchFilters) -> SearchFilters) {
        val next = change(_search.value.filters)
        if (next == _search.value.filters) return
        _search.update { it.copy(filters = next) }
        runSearch()
    }

    private fun runSearch() {
        searchJob?.cancel()
        val filters = _search.value.filters
        _search.update { it.copy(loading = true, error = null) }
        searchJob = viewModelScope.launch {
            try {
                if (filters.isEmpty) {
                    val rows = community.browse(filters.includeUnverified)
                    _search.update { it.copy(loading = false, categories = blocked.filterRows(rows), results = null) }
                } else {
                    val cards = community.search(filters)
                    _search.update { it.copy(loading = false, results = blocked.filter(cards)) }
                }
            } catch (e: CommunityException) {
                _search.update { it.copy(loading = false, error = CommunityMessages.of(e.error)) }
            }
        }
    }

    private fun loadDiscover() {
        _discover.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val feed = community.discover()
                val me = runCatching { community.me() }.getOrNull()
                _discover.update { it.copy(loading = false, feed = blocked.filter(feed), me = me) }
            } catch (e: CommunityException) {
                _discover.update { it.copy(loading = false, error = CommunityMessages.of(e.error)) }
            }
        }
        // À part : la sélection du serveur s'affiche sans attendre l'IA.
        viewModelScope.launch {
            val picks = ideas.picks()
            _discover.update { it.copy(picks = picks) }
        }
    }

    private companion object {
        const val QUERY_DEBOUNCE_MILLIS = 350L
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/** Fiche publique : ajout, note, signalement, variantes. */
data class PublicRecipeUi(
    val loading: Boolean = true,
    val recipe: PublicRecipe? = null,
    val error: UiText? = null,
    val saving: Boolean = false,
    /** Copie privée créée pendant cette visite (bouton « Ouvrir ma copie »). */
    val copyId: String? = null,
    val rating: Boolean = false,
    val reporting: Boolean = false,
    /** Auteur masqué pendant cette visite : la fiche se ferme. */
    val authorBlocked: Boolean = false
)

@HiltViewModel
class PublicRecipeViewModel @Inject constructor(
    private val community: CommunityRepository,
    private val saver: CommunitySaver,
    private val accountPrompt: AccountPrompt,
    private val blocked: BlockedAuthors,
    savedState: SavedStateHandle
) : ViewModel() {

    private val variantId: UUID = UUID.fromString(requireNotNull(savedState["variantId"]))

    private val _state = MutableStateFlow(PublicRecipeUi())
    val state: StateFlow<PublicRecipeUi> = _state.asStateFlow()

    private val _variants = MutableStateFlow<VariantsUi>(VariantsUi.Closed)
    val variants: StateFlow<VariantsUi> = _variants.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    init {
        load()
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val recipe = community.variant(variantId)
                _state.update { it.copy(loading = false, recipe = recipe) }
            } catch (e: CommunityException) {
                _state.update { it.copy(loading = false, error = CommunityMessages.of(e.error)) }
            }
        }
    }

    fun save() {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val copyId = saver.save(variantId)
                _state.update {
                    it.copy(
                        saving = false,
                        copyId = copyId.toString(),
                        recipe = it.recipe?.copy(saved = true, canRate = it.recipe.mine.not())
                    )
                }
                // Sa propre recette publiée : copie ajoutée, mais on ne note pas la sienne.
                val mine = _state.value.recipe?.mine == true
                _message.value = UiText.of(
                    if (mine) R.string.community_added_copy else R.string.community_added_can_rate
                )
            } catch (e: CommunityException) {
                _state.update { it.copy(saving = false) }
                _message.value = CommunityMessages.of(e.error)
            }
        }
    }

    fun rate(stars: Int) {
        if (!accountPrompt.requireAccount(R.string.account_required_rate)) return
        if (_state.value.rating) return
        _state.update { it.copy(rating = true) }
        viewModelScope.launch {
            try {
                val rating = community.rate(variantId, stars)
                _state.update {
                    it.copy(
                        rating = false,
                        recipe = it.recipe?.copy(
                            myStars = stars,
                            ratingAvg = rating.average,
                            ratingCount = rating.count
                        )
                    )
                }
                _message.value = UiText.of(R.string.community_thanks_rating)
            } catch (e: CommunityException) {
                _state.update { it.copy(rating = false) }
                _message.value = CommunityMessages.of(e.error)
            }
        }
    }

    fun report(reason: ReportReason, note: String?) {
        if (!accountPrompt.requireAccount(R.string.account_required_report)) return
        if (_state.value.reporting) return
        _state.update { it.copy(reporting = true) }
        viewModelScope.launch {
            try {
                val hidden = community.report(variantId, reason, note)
                _state.update { it.copy(reporting = false, recipe = it.recipe?.copy(reported = true)) }
                _message.value = if (hidden) {
                    UiText.of(R.string.community_report_hidden)
                } else {
                    UiText.of(R.string.community_report_sent)
                }
            } catch (e: CommunityException) {
                _state.update { it.copy(reporting = false) }
                _message.value = CommunityMessages.of(e.error)
            }
        }
    }

    /** Masque les recettes de cet auteur sur ce téléphone (règle Google Play : bloquer un utilisateur). */
    fun blockAuthor() {
        val pseudo = _state.value.recipe?.authorPseudo ?: return
        blocked.block(pseudo)
        _state.update { it.copy(authorBlocked = true) }
    }

    fun openVariants() {
        val familyId = _state.value.recipe?.familyId ?: return
        _variants.value = VariantsUi.Loading
        viewModelScope.launch {
            _variants.value = try {
                VariantsUi.Ready(_state.value.recipe?.familyTitle, community.familyVariants(familyId))
            } catch (e: CommunityException) {
                VariantsUi.Failed(CommunityMessages.of(e.error))
            }
        }
    }

    fun closeVariants() {
        _variants.value = VariantsUi.Closed
    }
}

/** « À vérifier » : une version à la fois, « Cohérente ? » Oui / Non + raisons. */
data class ReviewUi(
    val loading: Boolean = true,
    val queue: List<ReviewItem> = emptyList(),
    val submitting: Boolean = false,
    val reviewed: Int = 0,
    val error: UiText? = null
) {
    val current: ReviewItem? get() = queue.firstOrNull()
}

@HiltViewModel
class ReviewViewModel @Inject constructor(private val community: CommunityRepository) : ViewModel() {

    private val _state = MutableStateFlow(ReviewUi())
    val state: StateFlow<ReviewUi> = _state.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    init {
        load()
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                _state.update { it.copy(loading = false, queue = community.reviewQueue()) }
            } catch (e: CommunityException) {
                _state.update { it.copy(loading = false, error = CommunityMessages.of(e.error)) }
            }
        }
    }

    fun answer(approve: Boolean, reasons: List<String> = emptyList()) {
        val item = _state.value.current ?: return
        if (_state.value.submitting) return
        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val status = community.review(item.versionId, approve, reasons)
                if (status == PublicationStatus.VERIFIED) _message.value = UiText.of(R.string.community_review_verified)
                if (status == PublicationStatus.REJECTED) _message.value = UiText.of(R.string.community_review_rejected)
            } catch (e: CommunityException) {
                _message.value = CommunityMessages.of(e.error)
            }
            _state.update { it.copy(submitting = false, queue = it.queue.drop(1), reviewed = it.reviewed + 1) }
            if (_state.value.queue.isEmpty()) load()
        }
    }

    fun skip() = _state.update { it.copy(queue = it.queue.drop(1)) }
}

/** Administration : signalements, masquer / rétablir, changer de plat. */
data class AdminUi(
    val loading: Boolean = true,
    val reports: List<AdminReport> = emptyList(),
    val busy: Set<UUID> = emptySet(),
    val error: UiText? = null,
    /** Résultats de l'IA signalés (null : non chargés ou lecture impossible). */
    val aiReports: List<AiReport>? = null
)

@HiltViewModel
class AdminViewModel @Inject constructor(
    private val community: CommunityRepository,
    private val safety: SafetyRepository
) : ViewModel() {

    private val _state = MutableStateFlow(AdminUi())
    val state: StateFlow<AdminUi> = _state.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    init {
        load()
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                _state.update { it.copy(loading = false, reports = community.adminReports()) }
            } catch (e: CommunityException) {
                _state.update { it.copy(loading = false, error = CommunityMessages.of(e.error)) }
            }
        }
        viewModelScope.launch {
            val ai = safety.adminAiReports()
            _state.update { it.copy(aiReports = ai) }
        }
    }

    fun closeAiReport(id: String) {
        viewModelScope.launch {
            if (safety.closeAiReport(id)) {
                _state.update { s -> s.copy(aiReports = s.aiReports?.filterNot { it.id == id }) }
            } else {
                _message.value = UiText.of(R.string.admin_action_failed)
            }
        }
    }

    /** Suspend l'auteur de la recette : toutes ses recettes publiques sont masquées. */
    fun suspendAuthor(variantId: UUID) = act(variantId, UiText.of(R.string.admin_suspended)) {
        if (!safety.suspendAuthor(variantId, true)) throw CommunityException(CommunityError.Network)
    }

    fun setHidden(variantId: UUID, hidden: Boolean) = act(
        variantId,
        UiText.of(if (hidden) R.string.admin_recipe_hidden else R.string.admin_recipe_restored)
    ) {
        community.adminSetHidden(variantId, hidden)
    }

    fun move(variantId: UUID, familyTitle: String) = act(
        variantId,
        UiText.of(R.string.admin_recipe_moved, familyTitle.trim())
    ) {
        community.adminMoveVariant(variantId, familyTitle)
    }

    private fun act(variantId: UUID, done: UiText, block: suspend () -> Unit) {
        if (variantId in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + variantId) }
        viewModelScope.launch {
            try {
                block()
                _message.value = done
                _state.update { it.copy(reports = community.adminReports()) }
            } catch (e: CommunityException) {
                _message.value = CommunityMessages.of(e.error)
            }
            _state.update { it.copy(busy = it.busy - variantId) }
        }
    }
}
