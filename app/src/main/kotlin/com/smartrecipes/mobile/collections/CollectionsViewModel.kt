package com.smartrecipes.mobile.collections

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.files.CookbookPdf
import com.smartrecipes.mobile.library.LibraryViewModel
import com.smartrecipes.mobile.library.TagCount
import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.usecase.collection.AddRecipeToCollection
import com.smartrecipes.shared.domain.usecase.collection.CreateCollectionWithRecipes
import com.smartrecipes.shared.domain.usecase.collection.DeleteCollection
import com.smartrecipes.shared.domain.usecase.collection.ObserveCollectionMemberships
import com.smartrecipes.shared.domain.usecase.collection.ObserveCollections
import com.smartrecipes.shared.domain.usecase.collection.RemoveRecipeFromCollection
import com.smartrecipes.shared.domain.usecase.collection.RenameCollection
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Collection et ses recettes encore présentes dans la bibliothèque ; [covers] : photos de la vignette. */
data class CollectionSummary(
    val collection: RecipeCollection,
    val recipes: List<Recipe>,
    val covers: List<Recipe> = emptyList()
)

/** Associe collections, appartenances et bibliothèque (une recette supprimée n'est plus comptée). */
internal fun summarize(
    collections: List<RecipeCollection>,
    memberships: Map<CollectionId, List<RecipeId>>,
    library: List<Recipe>
): List<CollectionSummary> {
    val byId = library.associateBy { it.id }
    return collections.map { c ->
        CollectionSummary(c, memberships[c.id].orEmpty().mapNotNull { byId[it] })
    }
}

/** [tags] : étiquettes de la bibliothèque, pour créer une collection déjà remplie. */
data class CollectionsUiState(
    val collections: List<CollectionSummary> = emptyList(),
    val loading: Boolean = true,
    val tags: List<TagCount> = emptyList()
) {
    val isEmpty: Boolean get() = !loading && collections.isEmpty()
}

/** Onglet Collections (design §11.4). */
@HiltViewModel
class CollectionsViewModel @Inject constructor(
    observeCollections: ObserveCollections,
    observeMemberships: ObserveCollectionMemberships,
    observeLibrary: ObserveLibrary,
    private val createWithRecipes: CreateCollectionWithRecipes,
    private val covers: CollectionCovers
) : ViewModel() {

    private val _opened = MutableStateFlow<String?>(null)

    /** Collection tout juste créée, ouverte par l'écran pour montrer ce qu'elle contient. */
    val opened: StateFlow<String?> = _opened.asStateFlow()

    /** Bibliothèque vue par le dernier calcul de [state]. */
    private var recipesNow: List<Recipe> = emptyList()

    val state: StateFlow<CollectionsUiState> =
        combine(observeCollections(), observeMemberships(), observeLibrary()) { cols, members, recipes ->
            recipesNow = recipes
            val summaries = summarize(cols, members, recipes).map {
                it.copy(covers = covers.pick(it.collection.id, it.recipes))
            }
            CollectionsUiState(collections = summaries, loading = false, tags = LibraryViewModel.tagCounts(recipes))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CollectionsUiState())

    /**
     * Crée une collection ; avec [tag], elle reçoit tout de suite les recettes qui portent cette
     * étiquette (copie ponctuelle, comme depuis la bibliothèque).
     */
    fun create(name: String, tag: String? = null) {
        val library = recipesNow
        viewModelScope.launch {
            val ids = tag?.let { t -> library.filter { TagVocabulary.has(it.tags, t) }.map { it.id } }.orEmpty()
            _opened.value = createWithRecipes(name, ids)?.id?.toString()
        }
    }

    fun consumeOpened() {
        _opened.value = null
    }
}

data class CollectionDetailUiState(
    val summary: CollectionSummary? = null,
    val library: List<Recipe> = emptyList(),
    val loading: Boolean = true,
    val deleted: Boolean = false
) {
    val memberIds: Set<RecipeId> get() = summary?.recipes?.map { it.id }?.toSet().orEmpty()
}

/** Contenu d'une collection : recettes, ajout/retrait, renommage, suppression (design §11.4). */
@HiltViewModel
class CollectionDetailViewModel @Inject constructor(
    observeCollections: ObserveCollections,
    observeMemberships: ObserveCollectionMemberships,
    observeLibrary: ObserveLibrary,
    private val addRecipe: AddRecipeToCollection,
    private val removeRecipe: RemoveRecipeFromCollection,
    private val renameCollection: RenameCollection,
    private val deleteCollection: DeleteCollection,
    private val cookbook: CookbookPdf,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _makingPdf = MutableStateFlow(false)
    val makingPdf: StateFlow<Boolean> = _makingPdf.asStateFlow()

    /** Livre de recettes prêt à partager (consommé par l'écran). */
    private val _pdf = MutableStateFlow<File?>(null)
    val pdf: StateFlow<File?> = _pdf.asStateFlow()

    private val _pdfFailed = MutableStateFlow(false)
    val pdfFailed: StateFlow<Boolean> = _pdfFailed.asStateFlow()

    /** « Livre de recettes (PDF) » : la collection mise en page, à partager ou imprimer. */
    fun makePdf() {
        val summary = state.value.summary ?: return
        if (_makingPdf.value || summary.recipes.isEmpty()) return
        _makingPdf.value = true
        viewModelScope.launch {
            try {
                _pdf.value = cookbook.write(summary.collection.name, summary.recipes)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                AppLogger.warn("cookbook_pdf_failed type=${e::class.simpleName}")
                _pdfFailed.value = true
            } finally {
                _makingPdf.value = false
            }
        }
    }

    fun consumePdf() {
        _pdf.value = null
        _pdfFailed.value = false
    }

    private val collectionId: CollectionId = UUID.fromString(requireNotNull(savedStateHandle["collectionId"]))
    private val deleted = MutableStateFlow(false)

    val state: StateFlow<CollectionDetailUiState> =
        combine(observeCollections(), observeMemberships(), observeLibrary(), deleted) { cols, members, recipes, gone ->
            CollectionDetailUiState(
                summary = summarize(cols.filter { it.id == collectionId }, members, recipes).firstOrNull(),
                library = recipes,
                loading = false,
                deleted = gone
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CollectionDetailUiState())

    fun toggle(recipe: Recipe) {
        val member = recipe.id in state.value.memberIds
        viewModelScope.launch {
            if (member) removeRecipe(collectionId, recipe.id) else addRecipe(collectionId, recipe.id)
        }
    }

    fun rename(name: String) {
        val collection = state.value.summary?.collection ?: return
        viewModelScope.launch { renameCollection(collection, name, collection.emoji) }
    }

    fun delete() {
        viewModelScope.launch {
            deleteCollection(collectionId)
            deleted.value = true
        }
    }
}
