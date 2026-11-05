package com.smartrecipes.mobile.fridge

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.importing.ImportImageStore
import com.smartrecipes.mobile.kitchen.Kitchen
import com.smartrecipes.mobile.library.LibraryViewModel
import com.smartrecipes.mobile.photos.ImageCodec
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.fridge.FridgeMatch
import com.smartrecipes.shared.domain.fridge.FridgeMatcher
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.GeneratedRecipeInput
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.AddRecipesToShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Une recette réalisable avec le frigo : ingrédients présents et manquants. */
data class FridgeResult(val recipe: Recipe, val match: FridgeMatch, val missingNames: List<String>) {
    val total: Int get() = match.matchedCount + match.missingCount

    /** Presque tout est là : au plus 2 manquants et au moins 60 % des ingrédients. */
    val goodMatch: Boolean
        get() = match.missingCount <= MAX_MISSING_GOOD && total > 0 && match.matchedCount * 10 >= total * 6

    private companion object {
        const val MAX_MISSING_GOOD = 2
    }
}

/** Résultat de la dernière analyse de photo, affiché jusqu'à ce qu'on le ferme. */
data class ScanResult(val text: String, val error: Boolean)

/** État de l'écran « Mon frigo ». */
data class FridgeUiState(
    val entries: List<String> = emptyList(),
    val input: String = "",
    val suggestions: List<String> = emptyList(),
    val results: List<FridgeResult> = emptyList(),
    /** Aliments vus sur une photo mais mal visibles : à vérifier (clés sans accents). */
    val uncertain: Set<String> = emptySet(),
    val heavyAi: Boolean = false,
    val scanning: Boolean = false,
    /** Aperçu de la photo en cours d'analyse (balayée par l'animation). */
    val scanPreview: ImageBitmap? = null,
    val scanResult: ScanResult? = null,
    val servings: Int = GeneratedRecipeInput.DEFAULT_SERVINGS,
    val generating: Boolean = false,
    val message: String? = null
) {
    /** Aucune recette de la bibliothèque ne convient vraiment : proposer d'en inventer une. */
    val shouldSuggestGenerating: Boolean get() = entries.isNotEmpty() && results.none { it.goodMatch }

    fun isUncertain(entry: String): Boolean = LibraryViewModel.fold(entry) in uncertain
}

private data class FridgeExtras(
    val uncertain: Set<String> = emptySet(),
    val scanning: Boolean = false,
    val scanPreview: ImageBitmap? = null,
    val scanResult: ScanResult? = null,
    val servings: Int = GeneratedRecipeInput.DEFAULT_SERVINGS,
    val generating: Boolean = false,
    val message: String? = null
)

/**
 * « Mon frigo » (design §11.2) : ce que l'on a sous la main, en puces (gardé sur l'appareil) ;
 * les recettes de la bibliothèque sont classées par ingrédients manquants (sel, poivre, eau,
 * huile et sucre toujours comptés), les manquants s'ajoutent aux courses. En mode IA avancée :
 * une photo du frigo ou des placards remplit la liste (les aliments douteux sont signalés, tout
 * se corrige à la main), et si rien ne convient, l'IA invente une recette avec ce qu'il y a — elle
 * cuit en arrière-plan et arrive dans la bibliothèque comme un import.
 */
@HiltViewModel
class FridgeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    observeLibrary: ObserveLibrary,
    aiMode: AiMode,
    private val ensureShoppingList: EnsureShoppingList,
    private val addRecipes: AddRecipesToShoppingList,
    private val recipeAi: RecipeAi,
    private val captures: ImportImageStore,
    private val kitchen: Kitchen,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val prefs = context.getSharedPreferences("fridge", Context.MODE_PRIVATE)
    private val matcher = FridgeMatcher()
    private val entries = MutableStateFlow(loadEntries())
    private val input = MutableStateFlow("")
    private val extras = MutableStateFlow(FridgeExtras())

    private val base = combine(observeLibrary(), entries, input) { recipes, e, typed -> Triple(recipes, e, typed) }

    val state: StateFlow<FridgeUiState> = combine(base, extras, aiMode.heavyAiTask) { (recipes, e, typed), x, heavy ->
        FridgeUiState(
            entries = e,
            input = typed,
            suggestions = suggestions(recipes, typed, e),
            results = results(recipes, e),
            uncertain = x.uncertain,
            heavyAi = heavy,
            scanning = x.scanning,
            scanPreview = x.scanPreview,
            scanResult = x.scanResult,
            servings = x.servings,
            generating = x.generating,
            message = x.message
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FridgeUiState(entries = entries.value))

    fun onInput(value: String) {
        // Une virgule ou un retour à la ligne valide l'entrée (« œufs, tomates »).
        if (value.contains(',') || value.contains('\n')) {
            value.split(',', '\n').forEach(::add)
            input.value = ""
        } else {
            input.value = value
        }
    }

    fun submitInput() {
        add(input.value)
        input.value = ""
    }

    fun add(entry: String) {
        val clean = entry.trim().lowercase()
        if (clean.isEmpty()) return
        entries.update { current ->
            if (current.any { LibraryViewModel.fold(it) == LibraryViewModel.fold(clean) }) current else current + clean
        }
        save()
    }

    fun remove(entry: String) {
        entries.update { it - entry }
        extras.update { it.copy(uncertain = it.uncertain - LibraryViewModel.fold(entry)) }
        save()
    }

    /** Corrige un aliment (« yaourt » → « yaourt grec ») ; vide = retiré. Il n'est plus « à vérifier ». */
    fun rename(entry: String, value: String) {
        val clean = value.trim().lowercase()
        extras.update { it.copy(uncertain = it.uncertain - LibraryViewModel.fold(entry)) }
        entries.update { current ->
            val replaced = current.map { if (it == entry) clean else it }.filter { it.isNotEmpty() }
            replaced.distinctBy(LibraryViewModel::fold)
        }
        save()
    }

    /** Confirme un aliment douteux tel quel. */
    fun confirm(entry: String) = extras.update { it.copy(uncertain = it.uncertain - LibraryViewModel.fold(entry)) }

    fun clear() {
        entries.value = emptyList()
        extras.update { it.copy(uncertain = emptySet()) }
        save()
    }

    fun consumeMessage() = extras.update { it.copy(message = null) }

    fun dismissScanResult() = extras.update { it.copy(scanResult = null) }

    // --- Photo du frigo (IA avancée) ---

    fun newCaptureUri(): Uri = captures.newCapture().also { savedState[KEY_CAPTURE] = it.toString() }

    fun onCaptureResult(taken: Boolean) {
        val uri = savedState.get<String>(KEY_CAPTURE)?.let(Uri::parse) ?: return
        savedState.remove<String>(KEY_CAPTURE)
        if (taken) scan(listOf(uri), discardAfter = true) else captures.discardCapture(uri)
    }

    fun onCameraUnavailable() {
        savedState.remove<String>(KEY_CAPTURE)
        extras.update { it.copy(message = "Aucune application d’appareil photo. Choisissez une photo.") }
    }

    /** Lit les aliments sur les photos et les ajoute à la liste (les douteux sont signalés). */
    fun scan(uris: List<Uri>, discardAfter: Boolean = false) {
        val photos = uris.take(MAX_PHOTOS)
        if (photos.isEmpty() || extras.value.scanning) return
        extras.update { it.copy(scanning = true, scanResult = null, message = null) }
        val started = System.currentTimeMillis()
        viewModelScope.launch {
            AppLogger.info("fridge_scan_start photos=${photos.size}")
            val jpegs = withContext(Dispatchers.IO) {
                photos.mapIndexedNotNull { index, uri ->
                    ImageCodec.decode(context, uri, PHOTO_LONG, PHOTO_SHORT)?.let { bitmap ->
                        if (index == 0) {
                            val preview = ImageCodec.scaleDown(bitmap, PREVIEW_PX).asImageBitmap()
                            extras.update { it.copy(scanPreview = preview) }
                        }
                        ImageCodec.jpeg(bitmap, JPEG_QUALITY)
                    }
                }
            }
            if (discardAfter) photos.forEach(captures::discardCapture)
            var failed = true
            val message = if (jpegs.isEmpty()) {
                "Cette photo n’a pas pu être lue."
            } else {
                try {
                    val found = recipeAi.scanPantry(jpegs)
                    val before = entries.value.map(LibraryViewModel::fold).toSet()
                    found.forEach { add(it.name) }
                    val added = found.filter { LibraryViewModel.fold(it.name) !in before }
                    val doubtful = added.filterNot { it.sure }.map { LibraryViewModel.fold(it.name) }
                    extras.update { it.copy(uncertain = it.uncertain + doubtful) }
                    failed = found.isEmpty()
                    when {
                        found.isEmpty() -> "Aucun aliment reconnu. Essayez une photo plus nette, porte grande ouverte."
                        added.isEmpty() -> "Rien de nouveau : tout était déjà dans la liste."
                        doubtful.isEmpty() ->
                            "${added.size} aliment(s) ajouté(s). Retirez ou corrigez ce qui ne va pas."
                        else -> "${added.size} aliment(s) ajouté(s), ${doubtful.size} à vérifier (en pointillés)."
                    }
                } catch (e: ImportException) {
                    aiMessage(e.importError)
                }
            }
            // L'animation reste visible au moins un instant, même si la réponse est immédiate.
            delay((MIN_SCAN_MILLIS - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            AppLogger.info("fridge_scan_end failed=$failed")
            extras.update { it.copy(scanning = false, scanPreview = null, scanResult = ScanResult(message, failed)) }
        }
    }

    // --- Recette inventée (IA avancée) ---

    fun setServings(value: Int) = extras.update { it.copy(servings = value.coerceIn(1, MAX_SERVINGS)) }

    /** L'IA invente une recette avec ce qu'il y a ; elle cuit en arrière-plan comme un import. */
    fun generate() {
        val available = entries.value
        if (available.isEmpty() || extras.value.generating) return
        extras.update { it.copy(generating = true) }
        viewModelScope.launch {
            kitchen.start(CookingSource.GENERATED, GeneratedRecipeInput.encode(extras.value.servings, available))
            extras.update {
                it.copy(
                    generating = false,
                    message = "La recette est en cuisson : elle arrivera dans votre bibliothèque."
                )
            }
        }
    }

    /** Ajoute aux courses les ingrédients manquants de [result], pour le nombre de personnes de la recette. */
    fun addMissingToShopping(result: FridgeResult) {
        val missing = result.recipe.ingredients.filter { it.id in result.match.missingIngredientIds }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            val list = ensureShoppingList() ?: run {
                extras.update { it.copy(message = "Veuillez vous reconnecter.") }
                return@launch
            }
            val recipe = result.recipe.copy(ingredients = missing)
            val count = addRecipes(list, listOf(RecipeSelection(recipe, recipe.servings ?: DEFAULT_SERVINGS)))
            val text = if (count == 1) "1 article ajouté aux courses" else "$count articles ajoutés aux courses"
            extras.update { it.copy(message = text) }
        }
    }

    private fun aiMessage(error: ImportError): String =
        AiMessages.of(error, noResult = "Aucun aliment reconnu sur la photo.")

    private fun results(recipes: List<Recipe>, fridge: List<String>): List<FridgeResult> {
        if (fridge.isEmpty()) return emptyList()
        val byId = recipes.associateBy { it.id }
        return matcher.match(recipes, fridge).mapNotNull { match ->
            val recipe = byId[match.recipeId] ?: return@mapNotNull null
            val names = recipe.ingredients.filter { it.id in match.missingIngredientIds }.map { it.name }
            FridgeResult(recipe, match, names)
        }
    }

    private fun suggestions(recipes: List<Recipe>, typed: String, fridge: List<String>): List<String> {
        val needle = LibraryViewModel.fold(typed.trim())
        if (needle.length < 2) return emptyList()
        val have = fridge.map(LibraryViewModel::fold).toSet()
        return recipes.asSequence()
            .flatMap { it.ingredients.asSequence() }
            .map { it.name.trim().lowercase() }
            .filter { it.length in 2..MAX_SUGGESTION && LibraryViewModel.fold(it).contains(needle) }
            .filter { LibraryViewModel.fold(it) !in have }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(
                compareBy<Map.Entry<String, Int>> { !LibraryViewModel.fold(it.key).startsWith(needle) }
                    .thenByDescending { it.value }
                    .thenBy { it.key.length }
            )
            .take(SUGGESTIONS)
            .map { it.key }
            .toList()
    }

    private fun loadEntries(): List<String> =
        prefs.getString(KEY, null).orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    private fun save() {
        prefs.edit().putString(KEY, entries.value.joinToString("\n")).apply()
    }

    companion object {
        const val MAX_PHOTOS = 4
        private const val KEY = "entries"
        private const val KEY_CAPTURE = "fridge_capture"
        private const val SUGGESTIONS = 6
        private const val MAX_SUGGESTION = 40
        private const val DEFAULT_SERVINGS = 4
        private const val MAX_SERVINGS = 12

        // Assez grand pour lire les étiquettes d'un placard, assez petit pour l'envoi.
        private const val PHOTO_LONG = 1600
        private const val PHOTO_SHORT = 1200
        private const val JPEG_QUALITY = 80
        private const val PREVIEW_PX = 720
        private const val MIN_SCAN_MILLIS = 1_500L
    }
}
