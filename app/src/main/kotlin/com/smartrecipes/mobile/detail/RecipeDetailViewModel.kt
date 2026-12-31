package com.smartrecipes.mobile.detail

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.fridge.PantryPrefs
import com.smartrecipes.mobile.fridge.withFridgeNote
import com.smartrecipes.mobile.fridge.withStoredNote
import com.smartrecipes.mobile.importing.ImportImageStore
import com.smartrecipes.mobile.photos.FreeImage
import com.smartrecipes.mobile.photos.FreeImageResults
import com.smartrecipes.mobile.photos.FreeImageSearch
import com.smartrecipes.mobile.photos.PhotoResult
import com.smartrecipes.mobile.photos.RecipePhotos
import com.smartrecipes.mobile.pricing.Prices
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.withEnrichment
import com.smartrecipes.shared.domain.ai.withoutEnrichment
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.IngredientId
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.pricing.CostEstimate
import com.smartrecipes.shared.domain.pricing.LineCost
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.shopping.RecipeShopping
import com.smartrecipes.shared.domain.usecase.cooking.ObserveRecipeState
import com.smartrecipes.shared.domain.usecase.importing.ReanalyzeWithAi
import com.smartrecipes.shared.domain.usecase.importing.withAiReading
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import com.smartrecipes.shared.domain.usecase.shopping.AddRecipesToShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Résultats IA déjà calculés pour une recette. Gardés aussi sur l'appareil (2026-12-07) : la
 * nutrition de la semaine réutilise les estimations sans repayer l'IA. Une estimation vaut tant que
 * les ingrédients et le nombre de personnes ne changent pas ([nutritionBasis]) : ajouter une
 * étiquette, une photo ou une note ne la perd plus (2026-12-21).
 */
@Singleton
class AiResultsCache @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("ai_results", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val nutrition = ConcurrentHashMap<String, NutritionEstimate>()
    private val _version = MutableStateFlow(0)

    /** Change à chaque nouvelle estimation (pour recalculer ce qui en dépend). */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun nutrition(recipe: Recipe): NutritionEstimate? = nutrition[key(recipe)] ?: stored(recipe)

    fun put(recipe: Recipe, estimate: NutritionEstimate) {
        nutrition[key(recipe)] = estimate
        val value = StoredNutrition(
            updatedAt = recipe.updatedAt.toEpochMilli(),
            basis = nutritionBasis(recipe),
            servings = estimate.servings,
            kcal = estimate.kcal,
            proteinG = estimate.proteinG,
            carbsG = estimate.carbsG,
            fatG = estimate.fatG,
            fiberG = estimate.fiberG,
            confidence = estimate.confidence,
            note = estimate.note
        )
        prefs.edit().putString("n:${recipe.id}", json.encodeToString(StoredNutrition.serializer(), value)).apply()
        _version.value += 1
    }

    private fun stored(recipe: Recipe): NutritionEstimate? {
        val raw = prefs.getString("n:${recipe.id}", null) ?: return null
        val s = runCatching { json.decodeFromString(StoredNutrition.serializer(), raw) }.getOrNull() ?: return null
        // Estimation gardée avant le 2026-12-21 : sans base, elle suit la date de modification.
        val valid = s.basis?.let { it == nutritionBasis(recipe) } ?: (s.updatedAt == recipe.updatedAt.toEpochMilli())
        if (!valid) return null
        return NutritionEstimate(s.servings, s.kcal, s.proteinG, s.carbsG, s.fatG, s.fiberG, s.confidence, s.note)
            .also { nutrition[key(recipe)] = it }
    }

    private fun key(recipe: Recipe) = "${recipe.id}:${nutritionBasis(recipe)}"

    @Serializable
    private data class StoredNutrition(
        val updatedAt: Long,
        val basis: String? = null,
        val servings: Int,
        val kcal: Int,
        val proteinG: Int,
        val carbsG: Int,
        val fatG: Int,
        val fiberG: Int,
        val confidence: Double,
        val note: String? = null
    )
}

/** Ce dont dépend la nutrition par personne : ingrédients (dans l'ordre) et nombre de personnes. */
internal fun nutritionBasis(recipe: Recipe): String {
    val lines = recipe.ingredients.sortedBy { it.position }.joinToString("\n") { IngredientText.line(it) }
    return UUID.nameUUIDFromBytes("${recipe.servings ?: 0}\n$lines".toByteArray()).toString()
}

/** Estimation nutritionnelle affichée sur la fiche. */
sealed interface NutritionUi {
    data object Idle : NutritionUi
    data object Loading : NutritionUi
    data class Ready(val estimate: NutritionEstimate) : NutritionUi
    data class Failed(val message: UiText) : NutritionUi
}

/** Choix d'une photo libre : requête affichée (modifiable, jamais reformulée) et résultats. */
sealed interface FreeImagesUi {
    val query: String

    data class Loading(override val query: String) : FreeImagesUi

    /** [page] : dernière page chargée de [query] ; [loadingMore] pendant « Plus de photos ». */
    data class Ready(
        override val query: String,
        val images: List<FreeImage>,
        val page: Int = 1,
        val loadingMore: Boolean = false,
        val endReached: Boolean = false
    ) : FreeImagesUi

    data class Failed(override val query: String) : FreeImagesUi
}

/** Détail d'une recette (design §11.5). L'id est passé par l'argument de navigation « recipeId ». */
@HiltViewModel
class RecipeDetailViewModel @Inject constructor(
    private val prices: Prices,
    private val ensureShoppingList: EnsureShoppingList,
    private val addRecipesToShopping: AddRecipesToShoppingList,
    private val pantry: PantryPrefs,
    observeRecipe: ObserveRecipe,
    observeRecipeState: ObserveRecipeState,
    aiMode: AiMode,
    private val photos: RecipePhotos,
    private val freeImageSearch: FreeImageSearch,
    private val captures: ImportImageStore,
    private val recipeAi: RecipeAi,
    private val recipes: RecipeRepository,
    private val cache: AiResultsCache,
    private val userStates: UserStateRepository,
    private val jobs: CookingJobRepository,
    private val reanalyzeWithAi: ReanalyzeWithAi,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val recipeId: UUID = UUID.fromString(requireNotNull(savedState["recipeId"]))

    val recipe: StateFlow<Recipe?> =
        observeRecipe(recipeId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Étape enregistrée d'une cuisine en cours (sur cet appareil ou un autre), sinon null. */
    val savedStep: StateFlow<Int?> = observeRecipeState(recipeId)
        .map { state -> state?.cookingStep?.takeIf { state.cookingActive } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Nombre de personnes enregistré avec cette cuisine en cours, sinon null. */
    val savedServings: StateFlow<Int?> = observeRecipeState(recipeId)
        .map { state -> state?.cookingServings?.takeIf { state.cookingActive } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val favorite: StateFlow<Boolean> = userStates.observe(recipeId)
        .map { it?.isFavorite == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleFavorite() {
        val next = !favorite.value
        viewModelScope.launch { userStates.setFavorite(recipeId, next) }
    }

    /** Note sur 5 et notes libres, gardées avec le compte (N14, audit N1). */
    val personal: StateFlow<PersonalNotes> = userStates.observe(recipeId)
        .map { PersonalNotes(it?.personalRating, it?.personalNotes) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonalNotes())

    /** Toucher l'étoile déjà choisie retire la note. */
    fun rate(stars: Int) {
        val next = PersonalNotes.nextRating(personal.value.rating, stars)
        viewModelScope.launch { userStates.setPersonalRating(recipeId, next) }
    }

    fun saveNotes(text: String) {
        val clean = PersonalNotes.clean(text)
        viewModelScope.launch { userStates.setPersonalNotes(recipeId, clean) }
    }

    /** Mode IA avancée : illustration, nutrition, étiquettes proposées. */
    val heavyAi: StateFlow<Boolean> = aiMode.heavyAiTask

    /** Compte sans abonnement, offre payante active : l'atelier mène à l'offre. */
    val canSubscribe: StateFlow<Boolean> = aiMode.canSubscribe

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

    /** Recette analysée sur le téléphone, sans IA (import gratuit ou repli) : texte gardé pour l'IA. */
    val analyzedLocally: StateFlow<Boolean> = jobs.observeLocalAnalysis(recipeId)
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _improving = MutableStateFlow(false)
    val improving: StateFlow<Boolean> = _improving.asStateFlow()

    /** Message bref à afficher une fois (erreur ou confirmation). */
    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    init {
        viewModelScope.launch {
            recipe.collect { r ->
                if (r == null) return@collect
                val known = cache.nutrition(r)
                when {
                    known != null -> _nutrition.value = NutritionUi.Ready(known)
                    // Ingrédients ou portions modifiés : l'ancienne estimation ne vaut plus.
                    _nutrition.value is NutritionUi.Ready -> _nutrition.value = NutritionUi.Idle
                }
            }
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
        _message.value = UiText.of(R.string.photo_error_no_camera)
    }

    fun removePhoto() = launchPhoto { photos.remove(recipeId) }

    // --- Photo libre de droits (Openverse) ---

    private val _freeImages = MutableStateFlow<FreeImagesUi?>(null)
    val freeImages: StateFlow<FreeImagesUi?> = _freeImages.asStateFlow()
    private var freeSearch: Job? = null

    /**
     * Ouvre le choix sur le titre de la recette, tel quel : plus de reformulation (mots-clés de l'IA,
     * traduction mot à mot), jugée très mauvaise et retirée le 2026-11-09.
     */
    fun openFreeImages() {
        val r = recipe.value ?: return
        runFreeSearch(r.title.trim()) { freeImageSearch.searchExact(r.title, r.language) }
    }

    fun searchFreeImages(query: String) {
        if (query.isBlank()) return
        runFreeSearch(query.trim()) { freeImageSearch.searchExact(query, recipe.value?.language) }
    }

    /** « Plus de photos » : page suivante de la requête affichée, ajoutée à la grille. */
    fun moreFreeImages() {
        val ready = _freeImages.value as? FreeImagesUi.Ready ?: return
        if (ready.loadingMore || ready.endReached) return
        _freeImages.value = ready.copy(loadingMore = true)
        freeSearch = viewModelScope.launch {
            val next = runCatching { freeImageSearch.searchExact(ready.query, page = ready.page + 1).images }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            val known = ready.images.mapTo(HashSet()) { it.id }
            val added = next.filter { it.id !in known }
            _freeImages.value = ready.copy(
                images = ready.images + added,
                page = ready.page + 1,
                endReached = added.isEmpty()
            )
        }
    }

    fun closeFreeImages() {
        freeSearch?.cancel()
        _freeImages.value = null
    }

    fun useFreeImage(image: FreeImage) {
        closeFreeImages()
        launchPhoto { photos.setFromFreeImage(recipeId, image) }
    }

    suspend fun freeThumbnail(image: FreeImage): ImageBitmap? = freeImageSearch.thumbnail(image)

    private fun runFreeSearch(query: String, block: suspend () -> FreeImageResults) {
        freeSearch?.cancel()
        _freeImages.value = FreeImagesUi.Loading(query)
        freeSearch = viewModelScope.launch {
            _freeImages.value = try {
                // Toujours la requête affichée : le champ de recherche n'est jamais réécrit.
                FreeImagesUi.Ready(query, block().images)
            } catch (e: IOException) {
                AppLogger.warn("free_images_failed type=${e::class.simpleName}")
                FreeImagesUi.Failed(query)
            }
        }
    }

    private fun launchPhoto(block: suspend () -> PhotoResult) {
        viewModelScope.launch {
            (block() as? PhotoResult.Failed)?.let { _message.value = it.message }
        }
    }

    /**
     * « Améliorer avec l'IA » : le texte analysé sur le téléphone est relu par l'IA (un import du
     * quota du jour) ; ingrédients et étapes remplacés, titre, photo et réglages gardés
     * ([withAiReading]).
     */
    fun improveWithAi() {
        if (_improving.value) return
        _improving.value = true
        viewModelScope.launch {
            try {
                val text = jobs.observeLocalAnalysis(recipeId).first()?.input ?: return@launch
                val reading = reanalyzeWithAi(text).recipe
                val latest = recipe.value ?: return@launch
                recipes.save(latest.withAiReading(reading))
                jobs.clearLocalAnalysis(recipeId)
                _message.value = UiText.of(R.string.detail_local_improved)
            } catch (e: ImportException) {
                _message.value = AiMessages.of(e.importError)
            } finally {
                _improving.value = false
            }
        }
    }

    // --- Prix estimés ---

    /** Prix saisis par l'utilisateur (« Je paie plutôt… »). */
    val userPrices: StateFlow<Map<String, Double>> = prices.userPrices

    /** « Mes prix par rapport à la moyenne », en pour cent. */
    val priceAdjust: StateFlow<Int> = prices.adjustPercent

    /** Coût estimé (moyennes nationales) pour [servings] personnes. */
    fun estimate(recipe: Recipe, servings: Int, user: Map<String, Double>, adjust: Int): CostEstimate =
        prices.estimator(user, adjust).recipe(recipe, servings.takeIf { it > 0 })

    /** Prix estimé de chaque ingrédient pour [servings] personnes, affiché sur sa ligne (absent : non estimé). */
    fun ingredientPrices(
        recipe: Recipe,
        servings: Int,
        user: Map<String, Double>,
        adjust: Int
    ): Map<IngredientId, Double> = prices.estimator(user, adjust).recipeLines(recipe, servings.takeIf { it > 0 })
        .mapNotNull { (id, line) -> (line as? LineCost.Estimated)?.let { id to it.cost } }
        .toMap()

    fun setUserPrice(key: String, price: Double?) = prices.setUserPrice(key, price)

    // --- Courses ---

    private val _addingToShopping = MutableStateFlow(false)
    val addingToShopping: StateFlow<Boolean> = _addingToShopping.asStateFlow()

    /** Réglage « Mon frigo dans les courses » : les ingrédients cochés sont alors rangés dans Mon frigo. */
    val useFridge: StateFlow<Boolean> = pantry.enabled

    /**
     * Ajoute aux courses les ingrédients non cochés, pour [servings] personnes ; les cochés ([have] : déjà
     * à la maison) sont rangés dans Mon frigo (demandé le 2027-01-01), même si tout est coché.
     */
    fun addToShopping(have: Set<IngredientId>, servings: Int) {
        val r = recipe.value ?: return
        if (_addingToShopping.value) return
        val selection = RecipeShopping.selection(r, have, servings)
        val owned = RecipeShopping.owned(r, have)
        _addingToShopping.value = true
        viewModelScope.launch {
            try {
                if (selection == null) {
                    val stored = pantry.store(owned)
                    _message.value = withStoredNote(UiText.of(R.string.detail_shopping_all_checked), stored)
                    return@launch
                }
                val list = ensureShoppingList()
                _message.value = when {
                    list == null -> UiText.of(R.string.error_sign_in_again)
                    else -> {
                        val skipped = pantry.skipped(listOf(selection))
                        val count = addRecipesToShopping(list, listOf(selection), skipped)
                        val added = if (count == 0) {
                            UiText.of(R.string.detail_shopping_nothing, list.name)
                        } else {
                            UiText.Plural(R.plurals.detail_shopping_added, count, listOf(count, list.name))
                        }
                        // Après le calcul de [skipped] : « lait » coché ne doit pas écarter « lait de coco ».
                        withStoredNote(withFridgeNote(added, skipped.size), pantry.store(owned))
                    }
                }
            } finally {
                _addingToShopping.value = false
            }
        }
    }

    // --- IA avancée ---

    /**
     * Nombre de personnes d'une recette qui n'en avait pas (import sans « pour 4 personnes ») :
     * sans lui, le sélecteur de portions ne peut rien ajuster (signalé le 2026-12-19).
     */
    fun setBaseServings(servings: Int) {
        val r = recipe.value ?: return
        if (servings <= 0 || r.servings == servings) return
        viewModelScope.launch {
            val latest = recipe.value ?: r
            recipes.save(latest.copy(servings = servings))
        }
    }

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

    private val _tagsAdded = MutableStateFlow<TagsChange?>(null)

    /** Étiquettes que l'IA vient d'ajouter : annoncées une fois, avec « Annuler ». */
    val tagsAdded: StateFlow<TagsChange?> = _tagsAdded.asStateFlow()

    fun consumeTagsAdded() {
        _tagsAdded.value = null
    }

    /** « Annuler » : retire ce que l'IA a ajouté, garde ce qui a été modifié depuis. */
    fun undoTags(change: TagsChange) {
        val latest = recipe.value ?: return
        viewModelScope.launch { recipes.save(latest.withoutEnrichment(change.before, change.after)) }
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
                recipes.save(enriched)
                _tagsAdded.value = TagsChange(latest, enriched)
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
