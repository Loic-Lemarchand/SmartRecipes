package com.smartrecipes.mobile.importing

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.files.RecipeFileInbox
import com.smartrecipes.mobile.files.RecipeFiles
import com.smartrecipes.mobile.kitchen.Kitchen
import com.smartrecipes.shared.data.export.ForeignRecipe
import com.smartrecipes.shared.data.export.ForeignRecipes
import com.smartrecipes.shared.data.export.RecipeArchiveException
import com.smartrecipes.shared.domain.ai.AiQuotaMeter
import com.smartrecipes.shared.domain.ai.AiQuotaState
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.RecipeChoice
import com.smartrecipes.shared.domain.normalization.UrlNormalizer
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Source d'import active (design §10.1) : texte collé, lien, photos ou captures d'écran. */
enum class ImportSource { TEXT, LINK, IMAGES }

/** État de l'écran d'import (design §10.1). */
data class ImportUiState(
    val source: ImportSource = ImportSource.TEXT,
    val text: String = "",
    val url: String = "",
    /** Images réduites, dans l'ordre de la recette (chemins dans le stockage privé). */
    val images: List<String> = emptyList(),
    /** Images en cours de réduction (une vignette d'attente chacune). */
    val preparingImages: Int = 0,
    val clipboardLink: String? = null,
    val importing: Boolean = false,
    val errorMessage: UiText? = null,
    /** Cuisson lancée : l'écran se ferme, la recette apparaît « en cuisson » dans la bibliothèque. */
    val cookingStarted: Boolean = false,
    /** Fichier de recettes en cours de lecture, puis lu (l'aperçu s'ouvre). */
    val readingFile: Boolean = false,
    val fileReady: Boolean = false,
    /** Pile de fiches : chaque photo est une recette à part (sinon : une recette sur plusieurs photos). */
    val onePerPhoto: Boolean = false
) {
    /** Lien saisi valide (http ou https). */
    val urlValid: Boolean get() = UrlNormalizer.normalize(url) != null

    /** Texte au-delà de la limite du serveur (`parse-recipe` refuse plus de [MAX_TEXT] caractères). */
    val textTooLong: Boolean get() = text.trim().length > MAX_TEXT

    /** Places restantes pour des images. */
    val imageSlots: Int get() = (ImageSizing.MAX_IMAGES - images.size - preparingImages).coerceAtLeast(0)

    val canImport: Boolean
        get() = !importing && when (source) {
            ImportSource.TEXT -> text.trim().length in MIN_TEXT..MAX_TEXT
            ImportSource.LINK -> urlValid
            ImportSource.IMAGES -> images.isNotEmpty() && preparingImages == 0
        }

    companion object {
        const val MIN_TEXT = 20

        /** Un livre entier (limite de `parse-recipe`, et d'une ligne de la base locale). */
        const val MAX_TEXT = 400_000
    }
}

@HiltViewModel
class ImportViewModel @Inject constructor(
    private val kitchen: Kitchen,
    private val draftHolder: ImportDraftHolder,
    private val imageStore: ImportImageStore,
    private val savedState: SavedStateHandle,
    private val files: RecipeFiles,
    private val inbox: RecipeFileInbox,
    @ApplicationContext private val context: Context,
    private val quotaMeter: AiQuotaMeter
) : ViewModel() {

    /** Quota d'IA du jour (limite gratuite montrée avant d'être atteinte). */
    val aiQuota: StateFlow<AiQuotaState?> = quotaMeter.state

    fun today(): java.time.LocalDate = quotaMeter.today()

    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    /** Les images sont réduites une à une, dans l'ordre où elles ont été choisies. */
    private val preparing = Mutex()
    private var submitted = false

    fun onSourceSelected(source: ImportSource) {
        _state.update { it.copy(source = source, errorMessage = null) }
    }

    fun onTextChanged(value: String) {
        _state.update { it.copy(text = value, errorMessage = null) }
    }

    fun onUrlChanged(value: String) {
        _state.update { it.copy(url = value, errorMessage = null) }
    }

    /**
     * Contenu du presse-papiers lu à l'ouverture de l'écran (EX-06). Un lien n'est proposé qu'une
     * fois par lancement de l'application (hachage mémorisé dans [ImportDraftHolder]).
     */
    fun onClipboardRead(clipboardText: String?) {
        val proposal = ClipboardDetector.detectLink(clipboardText, draftHolder.proposedLinkHashes) ?: return
        draftHolder.proposedLinkHashes += proposal.hash
        _state.update { it.copy(clipboardLink = proposal.url) }
    }

    /** « Importer le lien copié ? » → oui : bascule sur la source lien, pré-remplie. */
    fun acceptClipboardLink() {
        val link = _state.value.clipboardLink ?: return
        _state.update { it.copy(source = ImportSource.LINK, url = link, clipboardLink = null, errorMessage = null) }
    }

    fun dismissClipboardLink() {
        _state.update { it.copy(clipboardLink = null) }
    }

    // --- Photos et captures d'écran ---

    /** Images choisies dans la galerie (dans l'ordre de sélection) ; au-delà des places : ignorées. */
    fun addImages(uris: List<Uri>) = addAll(uris) { imageStore.add(it) }

    /** Vidéo choisie dans la galerie : ses images clés rejoignent les images de la recette. */
    fun addVideo(uri: Uri) {
        if (_state.value.imageSlots == 0) return
        _state.update { it.copy(preparingImages = it.preparingImages + 1) }
        viewModelScope.launch {
            val frames = imageStore.addVideoFrames(uri)
            _state.update { s ->
                val room = (ImageSizing.MAX_IMAGES - s.images.size).coerceAtLeast(0)
                imageStore.delete(frames.drop(room))
                s.copy(
                    images = s.images + frames.take(room),
                    preparingImages = (s.preparingImages - 1).coerceAtLeast(0),
                    errorMessage = if (frames.isEmpty()) UiText.of(R.string.share_video_unreadable) else s.errorMessage
                )
            }
        }
    }

    /** Fichier à donner à l'appareil photo ; gardé si l'écran est recréé pendant la prise de vue. */
    fun newCaptureUri(): Uri = imageStore.newCapture().also { savedState[KEY_CAPTURE] = it.toString() }

    /** Retour de l'appareil photo. */
    fun onCaptureResult(taken: Boolean) {
        val uri = savedState.get<String>(KEY_CAPTURE)?.let(Uri::parse) ?: return
        savedState.remove<String>(KEY_CAPTURE)
        if (taken) addAll(listOf(uri)) { imageStore.addCapture(it) } else imageStore.discardCapture(uri)
    }

    fun onCameraUnavailable() {
        savedState.get<String>(KEY_CAPTURE)?.let { imageStore.discardCapture(Uri.parse(it)) }
        savedState.remove<String>(KEY_CAPTURE)
        _state.update { it.copy(errorMessage = UiText.of(R.string.photo_error_no_camera)) }
    }

    fun removeImage(path: String) {
        imageStore.delete(listOf(path))
        _state.update { it.copy(images = it.images - path, errorMessage = null) }
    }

    private fun addAll(uris: List<Uri>, prepare: suspend (Uri) -> String?) {
        val accepted = uris.take(_state.value.imageSlots)
        val skipped = uris.size - accepted.size
        _state.update {
            it.copy(
                source = ImportSource.IMAGES,
                preparingImages = it.preparingImages + accepted.size,
                errorMessage = if (skipped > 0) {
                    UiText.Plural(R.plurals.import_images_skipped, skipped, listOf(ImageSizing.MAX_IMAGES, skipped))
                } else {
                    null
                }
            )
        }
        if (accepted.isEmpty()) return
        viewModelScope.launch {
            preparing.withLock {
                accepted.forEach { uri ->
                    val path = prepare(uri)
                    _state.update {
                        it.copy(
                            images = if (path != null) it.images + path else it.images,
                            preparingImages = it.preparingImages - 1,
                            errorMessage = if (path == null) {
                                UiText.of(
                                    R.string.import_image_unreadable
                                )
                            } else {
                                it.errorMessage
                            }
                        )
                    }
                }
            }
        }
    }

    /**
     * Lance la cuisson : l'analyse (IA, repli local pour un texte) se fait en arrière-plan et la
     * recette est enregistrée quand elle est prête ; une fenêtre l'annonce alors.
     */
    fun submit() {
        val s = _state.value
        if (!s.canImport) return
        _state.update { it.copy(importing = true, errorMessage = null) }
        viewModelScope.launch {
            when (s.source) {
                ImportSource.TEXT -> kitchen.start(CookingSource.TEXT, s.text.trim())
                ImportSource.LINK -> kitchen.start(CookingSource.LINK, s.url.trim())
                ImportSource.IMAGES -> {
                    // Les images appartiennent désormais à la tâche de cuisson.
                    submitted = true
                    if (s.onePerPhoto) {
                        s.images.forEach { kitchen.start(CookingSource.IMAGES, it) }
                    } else {
                        kitchen.start(CookingSource.IMAGES, s.images.joinToString("\n"))
                    }
                }
            }
            _state.update { it.copy(importing = false, cookingStarted = true) }
        }
    }

    fun setOnePerPhoto(value: Boolean) = _state.update { it.copy(onePerPhoto = value) }

    /** Remet l'état à zéro après la fermeture de l'écran. */
    fun consumeNavigation() {
        _state.update { it.copy(cookingStarted = false, fileReady = false) }
    }

    /** « Fichier de recettes » (reçu d'un proche) : lu ici, puis ouvert dans l'aperçu. */
    fun openRecipeFile(uri: Uri) {
        if (_state.value.readingFile) return
        _state.update { it.copy(readingFile = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                inbox.put(files.read(uri), open = false)
                _state.update { it.copy(readingFile = false, fileReady = true) }
            } catch (e: RecipeArchiveException) {
                // Pas un fichier Faitout : export d'une autre application (Paprika, tableur CSV) ?
                val foreign = readForeign(uri)
                if (foreign.isEmpty()) {
                    _state.update { it.copy(readingFile = false, errorMessage = RecipeFiles.message(e.problem)) }
                } else {
                    startForeign(foreign)
                    _state.update { it.copy(readingFile = false, cookingStarted = true) }
                }
            }
        }
    }

    /**
     * Recettes d'une autre application : menu pour choisir lesquelles importer, puis une cuisson
     * chacune (l'analyse sur le téléphone suffit le plus souvent). Une seule recette, ou un export
     * trop gros pour le menu : tout part en cuisson.
     */
    private suspend fun startForeign(recipes: List<ForeignRecipe>) {
        val texts = recipes.map { it.toText().trim() }
        val all = texts.joinToString(SEPARATOR)
        if (recipes.size < 2 || all.length > ImportUiState.MAX_TEXT) {
            texts.forEach { kitchen.start(CookingSource.TEXT, it) }
            return
        }
        var start = 0
        val choices = recipes.zip(texts) { recipe, text ->
            RecipeChoice(recipe.title, start = start, end = start + text.length)
                .also { start += text.length + SEPARATOR.length }
        }
        kitchen.offer(all, choices)
    }

    private suspend fun readForeign(uri: Uri): List<ForeignRecipe> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER)
                while (out.size() < MAX_FOREIGN_BYTES) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
                ForeignRecipes.read(out.toByteArray())
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /** Écran fermé sans lancer la cuisson : les images réduites ne servent plus. */
    override fun onCleared() {
        if (!submitted) imageStore.delete(_state.value.images)
    }

    companion object {
        private const val KEY_CAPTURE = "pending_capture"
        private const val BUFFER = 64 * 1024
        private const val SEPARATOR = "\n\n"
        private const val MAX_FOREIGN_BYTES = 64 * 1024 * 1024

        @StringRes
        fun messageFor(error: ImportError, source: ImportSource): Int = when (error) {
            is ImportError.NoRecipeFound -> when (source) {
                ImportSource.LINK -> R.string.import_none_link
                ImportSource.IMAGES -> R.string.import_none_images
                ImportSource.TEXT -> R.string.import_none_text
            }
            is ImportError.SourceInaccessible ->
                if (error.screenshotHint) R.string.import_page_unreadable else R.string.import_page_unreachable
            is ImportError.QuotaExceeded -> R.string.import_quota
            is ImportError.AiTimeout, is ImportError.AiUnavailable -> R.string.import_ai_unavailable
            is ImportError.Unauthorized -> R.string.error_sign_in_again
            is ImportError.Network -> R.string.import_network
            is ImportError.InvalidInput -> when (source) {
                ImportSource.LINK -> R.string.import_invalid_link
                ImportSource.IMAGES -> R.string.import_invalid_images
                ImportSource.TEXT -> R.string.import_invalid_text
            }
            else -> R.string.import_failed
        }
    }
}
