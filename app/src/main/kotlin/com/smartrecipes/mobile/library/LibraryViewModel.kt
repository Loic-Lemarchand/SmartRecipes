package com.smartrecipes.mobile.library

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.shared.data.sync.SyncStatusStore
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.withEnrichment
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.DietRules
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.suggestion.PinnedBoard
import com.smartrecipes.shared.domain.usecase.collection.CreateCollection
import com.smartrecipes.shared.domain.usecase.collection.CreateCollectionWithRecipes
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Ordre d'affichage de la bibliothèque (EX-23). Ce n'est pas un filtre : il ne cache rien. */
enum class LibrarySortOrder(@StringRes val label: Int) {
    RECENT(R.string.sort_recent),
    ALPHABETICAL(R.string.sort_alphabetical),
    MOST_COOKED(R.string.sort_most_cooked),
    FASTEST(R.string.sort_fastest)
}

enum class LibraryLayout { GRID, LIST }

/** Une étiquette de la bibliothèque et le nombre de recettes qui la portent. */
data class TagCount(val tag: String, val count: Int)

/** Réglages de la bibliothèque choisis par l'utilisateur. */
data class LibrarySettings(
    val query: String = "",
    /** Étiquettes choisies comme filtres (clés sans accents) : une recette doit toutes les porter. */
    val selectedTags: Set<String> = emptySet(),
    val sort: LibrarySortOrder = LibrarySortOrder.RECENT,
    val layout: LibraryLayout = LibraryLayout.GRID,
    /** « Pour mon foyer » : masquer les recettes qui ne respectent pas les régimes du foyer. */
    val householdOnly: Boolean = false
)

/** Étiquetage des recettes qui n'en ont pas (mode IA avancée). */
data class TaggingProgress(val done: Int, val total: Int)

/** État de la bibliothèque (design §11.1). Les filtres sont les étiquettes des recettes. */
data class LibraryUiState(
    val recipes: List<Recipe> = emptyList(),
    val totalCount: Int = 0,
    val query: String = "",
    /** Toutes les étiquettes de la bibliothèque, les plus employées d'abord. */
    val tags: List<TagCount> = emptyList(),
    val selectedTags: Set<String> = emptySet(),
    val sort: LibrarySortOrder = LibrarySortOrder.RECENT,
    val layout: LibraryLayout = LibraryLayout.GRID,
    /** Recettes sans aucune étiquette (invisibles dès qu'un filtre est choisi). */
    val untaggedCount: Int = 0,
    val heavyAi: Boolean = false,
    val tagging: TaggingProgress? = null,
    val loading: Boolean = true,
    /** Recettes en cuisson ou ratées, affichées en tête de la bibliothèque. */
    val cooking: List<CookingJob> = emptyList(),
    /** Régimes et allergies du foyer (compte) : le filtre « Pour mon foyer » n'apparaît qu'avec eux. */
    val householdDiets: Set<DietFlag> = emptySet(),
    val householdOnly: Boolean = false,
    /** Recettes masquées par « Pour mon foyer ». */
    val hiddenForHousehold: Int = 0,
    /** Premier téléchargement des recettes du compte, juste après la connexion (2026-12-14). */
    val downloading: Boolean = false
) {
    /** Rien à montrer pour l'instant (aucune recette, rien en cuisson). */
    private val nothingYet: Boolean get() = !loading && totalCount == 0 && cooking.isEmpty()

    /** Bibliothèque vide (aucune recette du tout, pas seulement filtrée, et rien en cuisson). */
    val isEmpty: Boolean get() = nothingYet && !downloading

    /** Aucune recette sur le téléphone, mais celles du compte sont en cours de récupération. */
    val waitingForDownload: Boolean get() = nothingYet && downloading

    /** Recettes existantes, mais aucune ne correspond à la recherche ou aux étiquettes. */
    val noMatch: Boolean get() = !loading && totalCount > 0 && recipes.isEmpty()

    fun isSelected(tag: String): Boolean = TagVocabulary.key(tag) in selectedTags
}

/** Collection créée depuis le filtre de la bibliothèque. */
data class CreatedCollection(val id: String, val name: String, val count: Int)

/** Nom proposé pour une collection faite des étiquettes choisies (« Végétarien · Rapide »). */
internal fun collectionNameFor(state: LibraryUiState): String = state.tags
    .filter { state.isSelected(it.tag) }
    .joinToString(" · ") { it.tag }
    .replaceFirstChar { it.uppercase() }
    .take(CreateCollection.MAX_NAME)

/** Disposition et tri de la bibliothèque, mémorisés sur l'appareil. */
@Singleton
class LibraryPrefs @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    var layout: LibraryLayout
        get() = runCatching { LibraryLayout.valueOf(prefs.getString("layout", null).orEmpty()) }
            .getOrDefault(LibraryLayout.GRID)
        set(value) = prefs.edit().putString("layout", value.name).apply()

    var sort: LibrarySortOrder
        get() = runCatching { LibrarySortOrder.valueOf(prefs.getString("sort", null).orEmpty()) }
            .getOrDefault(LibrarySortOrder.RECENT)
        set(value) = prefs.edit().putString("sort", value.name).apply()

    var householdOnly: Boolean
        get() = prefs.getBoolean("household_only", false)
        set(value) = prefs.edit().putBoolean("household_only", value).apply()
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    observeLibrary: ObserveLibrary,
    cookingJobs: CookingJobRepository,
    aiMode: AiMode,
    private val recipes: RecipeRepository,
    private val recipeAi: RecipeAi,
    private val prefs: LibraryPrefs,
    userStates: UserStateRepository,
    preferences: PreferencesRepository,
    private val createWithRecipes: CreateCollectionWithRecipes,
    tagRequest: LibraryTagRequest,
    syncStatus: SyncStatusStore,
    private val tonight: TonightIdeas
) : ViewModel() {

    private val _createdCollection = MutableStateFlow<CreatedCollection?>(null)

    /** Collection tout juste créée depuis le filtre (message « Ouvrir »), consommée par l'écran. */
    val createdCollection: StateFlow<CreatedCollection?> = _createdCollection.asStateFlow()

    /**
     * S32 (2026-12-08) : collection créée avec les recettes affichées (étiquettes choisies, recherche).
     * Copie ponctuelle : les recettes étiquetées plus tard n'y entrent pas ; c'est ensuite une
     * collection ordinaire (ajouter, retirer, renommer).
     */
    fun createCollectionFromFilter(name: String) {
        val ids = state.value.recipes.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val collection = createWithRecipes(name, ids) ?: return@launch
            _createdCollection.value = CreatedCollection(collection.id.toString(), collection.name, ids.size)
        }
    }

    fun consumeCreatedCollection() {
        _createdCollection.value = null
    }

    private val householdDiets = preferences.observePreferences().map { it.dietFlags }.distinctUntilChanged()

    /**
     * « Ce soir ? » : ce que l'IA a choisi aujourd'hui dans la bibliothèque et la Communauté
     * ([TonightIdeas], 2027-01-01), sinon les règles seules. Affiché en tête, sans recherche ni filtre.
     */
    val tonightIdeas: StateFlow<List<TonightIdea>> =
        combine(
            observeLibrary(),
            userStates.observeAll(),
            householdDiets,
            tonight.saved
        ) { all, states, diets, saved ->
            // Épinglées : déjà dans « À faire », juste au-dessus.
            TonightList.of(
                saved = saved,
                user = tonight.user(),
                library = all,
                states = states,
                household = diets,
                now = Instant.now(),
                today = LocalDate.now(),
                pinned = PinnedBoard.of(all, states)
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val tonightInput =
        combine(observeLibrary(), userStates.observeAll(), householdDiets) { all, states, diets ->
            Triple(all, states, diets)
        }

    /** Écran affiché : demande le choix du jour à l'IA, une fois la bibliothèque arrivée sur le téléphone. */
    fun refreshTonight() {
        if (tonightJob?.isActive == true) return
        tonightJob = viewModelScope.launch(Dispatchers.Default) {
            val (all, states, diets) = tonightInput.first { it.first.isNotEmpty() }
            tonight.refresh(all, states, diets, PinnedBoard.of(all, states))
        }
    }

    private var tonightJob: Job? = null

    private val settings = MutableStateFlow(
        LibrarySettings(sort = prefs.sort, layout = prefs.layout, householdOnly = prefs.householdOnly)
    )

    private val tagging = MutableStateFlow<TaggingProgress?>(null)

    /**
     * Texte tapé dans la recherche, affiché tel quel et tout de suite par le champ (signalé le
     * 2026-11-08 : chaque lettre figeait l'application quand le champ attendait le filtrage).
     */
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    init {
        // Étiquette touchée sur la fiche d'une recette : la bibliothèque n'affiche plus qu'elle.
        viewModelScope.launch {
            tagRequest.tag.filterNotNull().collect { tag ->
                settings.update { it.copy(selectedTags = setOf(TagVocabulary.key(tag))) }
                tagRequest.consume()
            }
        }
    }

    /**
     * Bibliothèque préparée une fois par changement (texte de recherche sans accents, étiquettes),
     * hors du fil principal : la frappe ne recalcule que le filtre.
     */
    private val indexed = observeLibrary()
        .map { all -> IndexedLibrary.of(all) }
        .flowOn(Dispatchers.Default)

    /** Filtrage après une courte pause de frappe ; effacer la recherche est immédiat. */
    @OptIn(FlowPreview::class)
    private val searched = _query.debounce { if (it.isBlank()) 0L else QUERY_DEBOUNCE_MILLIS }

    private val base = combine(indexed, cookingJobs.observeAll(), settings, searched) { lib, jobs, s, q ->
        Base(lib, jobs, s.copy(query = q))
    }

    val state: StateFlow<LibraryUiState> =
        combine(
            base,
            aiMode.heavyAiTask,
            tagging.asStateFlow(),
            householdDiets,
            syncStatus.firstDownload
        ) { (lib, jobs, s), heavy, progress, diets, downloading ->
            val words = searchWords(s.query)
            val household = if (s.householdOnly) diets else emptySet()
            val fits = { recipe: Recipe -> lib.contradicted.getValue(recipe.id).none { it in household } }
            val visible = lib.recipes.filter {
                matchesTags(it, s.selectedTags) && matchesWords(lib.haystacks.getValue(it.id), words) && fits(it)
            }
            LibraryUiState(
                recipes = sorted(visible, s.sort),
                totalCount = lib.recipes.size,
                query = s.query,
                tags = lib.tags,
                selectedTags = s.selectedTags,
                sort = s.sort,
                layout = s.layout,
                untaggedCount = lib.untagged,
                heavyAi = heavy,
                tagging = progress,
                loading = false,
                cooking = jobs.filter { it.status in LISTED_JOBS },
                householdDiets = diets,
                householdOnly = s.householdOnly && diets.isNotEmpty(),
                hiddenForHousehold = lib.recipes.count { !fits(it) },
                downloading = downloading
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = LibraryUiState()
            )

    fun onQueryChanged(value: String) {
        _query.value = value
    }

    private data class Base(val lib: IndexedLibrary, val jobs: List<CookingJob>, val settings: LibrarySettings)

    /** Recettes, texte de recherche de chacune, étiquettes comptées : calculés une fois par changement. */
    private class IndexedLibrary(
        val recipes: List<Recipe>,
        val haystacks: Map<java.util.UUID, String>,
        val tags: List<TagCount>,
        val untagged: Int,
        /** Régimes contredits par les ingrédients de chaque recette ([DietRules]), calculés une fois. */
        val contradicted: Map<java.util.UUID, Set<DietFlag>>
    ) {
        companion object {
            fun of(all: List<Recipe>) = IndexedLibrary(
                recipes = all,
                haystacks = all.associate { it.id to haystack(it) },
                tags = tagCounts(all),
                untagged = all.count { it.tags.isEmpty() },
                contradicted = all.associate { it.id to DietRules.conflicts(it, DietFlag.entries.toSet()) }
            )
        }
    }

    /** « Pour mon foyer » : active ou retire le filtre des régimes du foyer. */
    fun toggleHousehold() = settings.update { s ->
        s.copy(householdOnly = !s.householdOnly).also { prefs.householdOnly = it.householdOnly }
    }

    /** Ajoute ou retire une étiquette des filtres. */
    fun toggleTag(tag: String) = settings.update { s ->
        val key = TagVocabulary.key(tag)
        s.copy(selectedTags = if (key in s.selectedTags) s.selectedTags - key else s.selectedTags + key)
    }

    fun clearTags() = settings.update { it.copy(selectedTags = emptySet()) }

    fun onSortSelected(value: LibrarySortOrder) {
        prefs.sort = value
        settings.update { it.copy(sort = value) }
    }

    fun toggleLayout() {
        val next = if (settings.value.layout == LibraryLayout.GRID) LibraryLayout.LIST else LibraryLayout.GRID
        prefs.layout = next
        settings.update { it.copy(layout = next) }
    }

    /**
     * Mode IA avancée : étiquette, une à une, les recettes qui n'en ont aucune (créées à la main ou
     * importées avant les étiquettes), avec le vocabulaire de la bibliothèque.
     */
    fun tagUntagged() {
        if (tagging.value != null) return
        viewModelScope.launch {
            val untagged = recipes.observeAll().first().filter { it.tags.isEmpty() }
            if (untagged.isEmpty()) return@launch
            tagging.value = TaggingProgress(0, untagged.size)
            untagged.forEachIndexed { index, recipe ->
                val known = TagVocabulary.byFrequency(recipes.observeAll().first().map { it.tags })
                try {
                    val enrichment = recipeAi.enrich(recipe, known)
                    val latest = recipes.observeRecipe(recipe.id).first() ?: recipe
                    recipes.save(latest.withEnrichment(enrichment))
                } catch (_: ImportException) {
                    // Quota ou IA indisponible : on s'arrête, les recettes restantes gardent leur état.
                    tagging.value = null
                    return@launch
                }
                tagging.value = TaggingProgress(index + 1, untagged.size)
            }
            tagging.value = null
        }
    }

    companion object {
        /** Cuissons montrées en tête : en cours, ratées, ou en attente d'un choix. */
        private val LISTED_JOBS = setOf(CookingStatus.COOKING, CookingStatus.FAILED, CookingStatus.CHOICE)

        /** Durée affichée : temps total, sinon préparation + cuisson. */
        fun totalMinutes(recipe: Recipe): Int? = recipe.totalTimeMin
            ?: listOfNotNull(recipe.prepTimeMin, recipe.cookTimeMin).takeIf { it.isNotEmpty() }?.sum()

        /** La recette porte toutes les étiquettes choisies (clés sans accents ni casse). */
        fun matchesTags(recipe: Recipe, selected: Set<String>): Boolean {
            if (selected.isEmpty()) return true
            val keys = recipe.tags.map(TagVocabulary::key).toSet()
            return keys.containsAll(selected)
        }

        /**
         * Recherche locale sans accents ni casse : chaque mot doit se trouver dans le titre, les
         * étiquettes, les ingrédients, la cuisine ou la source (« poulet curry » → les deux).
         */
        fun matchesQuery(recipe: Recipe, query: String): Boolean = matchesWords(haystack(recipe), searchWords(query))

        /** Mots de la recherche, sans accents ni casse. */
        fun searchWords(query: String): List<String> = fold(query.trim()).split(WHITESPACE).filter { it.isNotEmpty() }

        /** Chaque mot apparaît dans le texte de recherche (champs séparés : pas de mot à cheval). */
        fun matchesWords(haystack: String, words: List<String>): Boolean = words.all { haystack.contains(it) }

        /** Titre, cuisine, source, étiquettes et ingrédients, sans accents ni casse, un champ par ligne. */
        fun haystack(recipe: Recipe): String = (
            sequenceOf(recipe.title, recipe.cuisine.orEmpty(), recipe.sourceName.orEmpty()) +
                recipe.tags.asSequence() +
                recipe.ingredients.asSequence().map { it.name }
            ).joinToString("\n", transform = ::fold)

        private const val QUERY_DEBOUNCE_MILLIS = 150L
        private val WHITESPACE = Regex("\\s+")

        fun sorted(recipes: List<Recipe>, order: LibrarySortOrder): List<Recipe> = when (order) {
            LibrarySortOrder.RECENT -> recipes.sortedByDescending { it.updatedAt }
            LibrarySortOrder.ALPHABETICAL -> recipes.sortedBy { fold(it.title) }
            LibrarySortOrder.MOST_COOKED -> recipes.sortedWith(
                compareByDescending<Recipe> { it.cookedCount }.thenByDescending { it.updatedAt }
            )
            LibrarySortOrder.FASTEST -> recipes.sortedBy { totalMinutes(it) ?: Int.MAX_VALUE }
        }

        /** Étiquettes de la bibliothèque avec leur nombre de recettes, les plus employées d'abord. */
        fun tagCounts(recipes: List<Recipe>): List<TagCount> {
            val ordered = TagVocabulary.byFrequency(recipes.map { it.tags }, limit = Int.MAX_VALUE)
            return ordered.map { tag -> TagCount(tag, recipes.count { TagVocabulary.has(it.tags, tag) }) }
        }

        private val MARKS = Regex("\\p{M}+")

        fun fold(text: String): String = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()
    }
}
