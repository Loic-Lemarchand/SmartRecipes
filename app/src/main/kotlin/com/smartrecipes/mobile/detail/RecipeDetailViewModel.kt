package com.smartrecipes.mobile.detail

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.importing.ImportImageStore
import com.smartrecipes.mobile.photos.PhotoResult
import com.smartrecipes.mobile.photos.RecipePhotos
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.withEnrichment
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.usecase.cooking.ObserveRecipeState
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Résultats IA déjà calculés pour une version d'une recette (id + date de modification). */
@Singleton
class AiResultsCache @Inject constructor() {
    private val nutrition = ConcurrentHashMap<String, NutritionEstimate>()

    fun nutrition(recipe: Recipe): NutritionEstimate? = nutrition[key(recipe)]

    fun put(recipe: Recipe, estimate: NutritionEstimate) {
        nutrition[key(recipe)] = estimate
    }

    private fun key(recipe: Recipe) = "${recipe.id}:${recipe.updatedAt.toEpochMilli()}"
}

/** Estimation nutritionnelle affichée sur la fiche. */
sealed interface NutritionUi {
    data object Idle : NutritionUi
    data object Loading : NutritionUi
    data class Ready(val estimate: NutritionEstimate) : NutritionUi
    data class Failed(val message: String) : NutritionUi
}

/** Détail d'une recette (design §11.5). L'id est passé par l'argument de navigation « recipeId ». */
@HiltViewModel
class RecipeDetailViewModel @Inject constructor(
    observeRecipe: ObserveRecipe,
    observeRecipeState: ObserveRecipeState,
    aiMode: AiMode,
    private val photos: RecipePhotos,
    private val captures: ImportImageStore,
    private val recipeAi: RecipeAi,
    private val recipes: RecipeRepository,
    private val cache: AiResultsCache,
    private val userStates: UserStateRepository,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val recipeId: UUID = UUID.fromString(requireNotNull(savedState["recipeId"]))

    val recipe: StateFlow<Recipe?> =
        observeRecipe(recipeId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Étape enregistrée d'une cuisine en cours (sur cet appareil ou un autre), sinon null. */
    val savedStep: StateFlow<Int?> = observeRecipeState(recipeId)
        .map { state -> state?.cookingStep?.takeIf { state.cookingActive } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val favorite: StateFlow<Boolean> = userStates.observe(recipeId)
        .map { it?.isFavorite == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleFavorite() {
        val next = !favorite.value
        viewModelScope.launch { userStates.setFavorite(recipeId, next) }
    }

    /** Mode IA avancée : illustration, nutrition, étiquettes proposées. */
    val heavyAi: StateFlow<Boolean> = aiMode.heavyAiTask

    /** Illustration en cours de génération par l'IA (animation « l'IA dessine »). */
    val illustrating: StateFlow<Boolean> = photos.illustrating
        .map { recipeId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Photo en cours d'envoi ou d'illustration (continue même si l'on quitte la fiche). */
    val photoBusy: StateFlow<Boolean> = photos.busy
        .map { recipeId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _nutrition = MutableStateFlow<NutritionUi>(NutritionUi.Idle)
    val nutrition: StateFlow<NutritionUi> = _nutrition.asStateFlow()

    private val _enriching = MutableStateFlow(false)
    val enriching: StateFlow<Boolean> = _enriching.asStateFlow()

    /** Message bref à afficher une fois (erreur ou confirmation). */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        viewModelScope.launch {
            recipe.collect { r -> if (r != null) cache.nutrition(r)?.let { _nutrition.value = NutritionUi.Ready(it) } }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    // --- Photo ---

    fun setPhoto(uri: Uri) = launchPhoto { photos.setFromUri(recipeId, uri) }

    fun newCaptureUri(): Uri = captures.newCapture().also { savedState[KEY_CAPTURE] = it.toString() }

    fun onCaptureResult(taken: Boolean) {
        val uri = savedState.get<String>(KEY_CAPTURE)?.let(Uri::parse) ?: return
        savedState.remove<String>(KEY_CAPTURE)
        if (!taken) {
            captures.discardCapture(uri)
            return
        }
        launchPhoto { photos.setFromUri(recipeId, uri).also { captures.discardCapture(uri) } }
    }

    fun onCameraUnavailable() {
        savedState.get<String>(KEY_CAPTURE)?.let { captures.discardCapture(Uri.parse(it)) }
        savedState.remove<String>(KEY_CAPTURE)
        _message.value = "Aucune application d’appareil photo. Choisissez une image."
    }

    fun illustrate() = launchPhoto { photos.illustrate(recipeId) }

    fun removePhoto() = launchPhoto { photos.remove(recipeId) }

    private fun launchPhoto(block: suspend () -> PhotoResult) {
        viewModelScope.launch {
            (block() as? PhotoResult.Failed)?.let { _message.value = it.message }
        }
    }

    // --- IA avancée ---

    fun estimateNutrition() {
        val r = recipe.value ?: return
        if (_nutrition.value == NutritionUi.Loading) return
        _nutrition.value = NutritionUi.Loading
        viewModelScope.launch {
            _nutrition.value = try {
                recipeAi.nutrition(r).also { cache.put(r, it) }.let(NutritionUi::Ready)
            } catch (e: ImportException) {
                NutritionUi.Failed(AiMessages.of(e.importError))
            }
        }
    }

    /** Étiquettes, régimes, cuisine et difficulté proposés par l'IA, ajoutés sans rien retirer. */
    fun suggestTags() {
        val r = recipe.value ?: return
        if (_enriching.value) return
        _enriching.value = true
        viewModelScope.launch {
            try {
                val known = TagVocabulary.byFrequency(recipes.observeAll().first().map { it.tags })
                val enrichment = recipeAi.enrich(r, known)
                val latest = recipe.value ?: r
                val enriched = latest.withEnrichment(enrichment)
                val added = (enriched.tags - latest.tags.toSet()).size + (enriched.dietFlags - latest.dietFlags).size
                recipes.save(enriched)
                _message.value = if (added == 0) "Aucune étiquette à ajouter." else "$added étiquette(s) ajoutée(s)."
            } catch (e: ImportException) {
                _message.value = AiMessages.of(e.importError)
            } finally {
                _enriching.value = false
            }
        }
    }

    private companion object {
        const val KEY_CAPTURE = "pending_photo_capture"
    }
}
