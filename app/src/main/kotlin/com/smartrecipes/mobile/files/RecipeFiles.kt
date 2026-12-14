package com.smartrecipes.mobile.files

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.PhotoResult
import com.smartrecipes.mobile.photos.RecipeImageLoader
import com.smartrecipes.mobile.photos.RecipePhotos
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.export.ArchiveProblem
import com.smartrecipes.shared.data.export.RecipeArchive
import com.smartrecipes.shared.data.export.RecipeArchiveException
import com.smartrecipes.shared.data.export.SharedRecipe
import com.smartrecipes.shared.domain.model.ImageCredit
import com.smartrecipes.shared.domain.model.ImageSource
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fichier de recettes prêt à partager (cache de l'application). */
data class ExportedFile(val file: File, val name: String, val count: Int, val missingPhotos: Int)

/** Fichier de recettes lu, en attente de l'aperçu « Importer ». */
class ReceivedFile(val name: String?, val recipes: List<SharedRecipe>)

/**
 * Fichier reçu (sélecteur de l'écran Importer, ou « Ouvrir avec / Partager → SmartRecipes ») gardé
 * en mémoire pour l'aperçu. [openRequested] : reçu d'une autre application, la navigation ouvre
 * l'aperçu dès que l'utilisateur est connecté.
 */
@Singleton
class RecipeFileInbox @Inject constructor() {
    private val _file = MutableStateFlow<ReceivedFile?>(null)
    val file: StateFlow<ReceivedFile?> = _file.asStateFlow()

    private val _openRequested = MutableStateFlow(false)
    val openRequested: StateFlow<Boolean> = _openRequested.asStateFlow()

    fun put(file: ReceivedFile, open: Boolean) {
        _file.value = file
        if (open) _openRequested.value = true
    }

    fun consumeOpen() {
        _openRequested.value = false
    }

    fun clear() {
        _file.value = null
    }
}

/**
 * Partage privé des recettes par fichier (`.smartrecipes`, voir [RecipeArchive]) et suppression :
 * l'export embarque les photos, l'import crée des recettes privées (`IMPORTED`) puis envoie leurs
 * photos en arrière-plan, la suppression retire aussi les images du stockage.
 */
@Singleton
class RecipeFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recipes: RecipeRepository,
    private val photos: RecipePhotos,
    private val images: RecipeImageLoader,
    private val currentUser: CurrentUserProvider
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Écrit le fichier des recettes, dans l'ordre donné. Lève [IOException]. */
    suspend fun export(list: List<Recipe>): ExportedFile = withContext(Dispatchers.IO) {
        val root = File(context.cacheDir, EXPORTS).apply { mkdirs() }
        // Les exports précédents ont eu le temps d'être envoyés.
        val stale = System.currentTimeMillis() - STALE_MILLIS
        root.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.deleteRecursively() }
        var missing = 0
        // Beaucoup de recettes : les miniatures suffisent et gardent le fichier léger (il est lu
        // en mémoire à l'import).
        val thumbnails = list.size > RecipeArchive.FULL_PHOTOS_MAX
        val shared = list.map { recipe ->
            val path = if (thumbnails) recipe.thumbPath ?: recipe.imagePath else recipe.imagePath ?: recipe.thumbPath
            val photo = path?.let { images.bytes(it) }
            if (path != null && photo == null) missing++
            SharedRecipe(RecipeArchive.fromRecipe(recipe), photo)
        }
        val name = RecipeArchive.fileName(list.map { it.title })
        // Un dossier par export : le fichier garde le nom lisible choisi.
        val target = File(File(root, UUID.randomUUID().toString()).apply { mkdirs() }, name)
        target.outputStream().buffered().use { RecipeArchive.write(shared, it, Instant.now()) }
        AppLogger.info("recipes_exported count=${list.size} missing_photos=$missing")
        ExportedFile(target, name, list.size, missing)
    }

    /** Lit un fichier choisi ou reçu. Lève [RecipeArchiveException]. */
    suspend fun read(uri: Uri): ReceivedFile = withContext(Dispatchers.IO) {
        val recipes = try {
            context.contentResolver.openInputStream(uri)?.use { RecipeArchive.read(it.buffered()) }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: throw RecipeArchiveException(ArchiveProblem.UNREADABLE)
        ReceivedFile(displayName(uri), recipes)
    }

    /** Empreintes des recettes de la bibliothèque, pour repérer celles du fichier déjà présentes. */
    suspend fun libraryFingerprints(): Set<String> = recipes.observeAll().first()
        .map { r -> RecipeArchive.fingerprint(r.title, r.ingredients.map { it.name }) }
        .toSet()

    /**
     * Ajoute les recettes à la bibliothèque, la première du fichier en tête des « Récentes ». Les
     * photos sont envoyées ensuite, une à une, en arrière-plan. Renvoie le nombre de recettes.
     */
    suspend fun import(selected: List<SharedRecipe>): Int {
        val owner = currentUser.currentUserId() ?: return 0
        val now = Instant.now()
        val withPhotos = mutableListOf<Pair<RecipeId, ByteArray>>()
        selected.asReversed().forEach { shared ->
            val id = UUID.randomUUID()
            recipes.save(RecipeArchive.toRecipe(shared.recipe, id, owner, now))
            shared.photo?.let { withPhotos += id to it }
        }
        AppLogger.info("recipes_imported_from_file count=${selected.size}")
        if (withPhotos.isNotEmpty()) {
            scope.launch {
                // Photo reçue d'un autre utilisateur : origine inconnue, donc jamais republiée (comme un site).
                val received = ImageCredit(ImageSource.WEB)
                withPhotos.asReversed().forEach { (id, bytes) ->
                    if (photos.setFromBytes(id, bytes, received) is PhotoResult.Failed) {
                        AppLogger.warn("shared_file_photo_failed")
                    }
                }
            }
        }
        return selected.size
    }

    /** Supprime les recettes (sur tous les appareils), puis leurs images en arrière-plan. */
    suspend fun delete(list: List<Recipe>) {
        list.forEach { recipes.softDelete(it.id) }
        AppLogger.info("recipes_deleted count=${list.size}")
        scope.launch { list.forEach { photos.deleteFilesOf(it) } }
    }

    /** Copie le fichier exporté vers l'emplacement choisi (« Enregistrer sur le téléphone »). */
    suspend fun saveTo(file: ExportedFile, target: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(target)?.use { out ->
                file.file.inputStream().use { it.copyTo(out) }
            } != null
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    companion object {
        private const val EXPORTS = "exports"
        private const val STALE_MILLIS = 60 * 60 * 1000L
        private const val AUTHORITY_SUFFIX = ".files"

        /** Feuille de partage du système pour le fichier exporté (messagerie, e-mail, Drive…). */
        fun shareIntent(context: Context, file: ExportedFile): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY_SUFFIX", file.file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = RecipeArchive.MIME_TYPE
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name.removeSuffix(RecipeArchive.EXTENSION))
                putExtra(
                    Intent.EXTRA_TEXT,
                    context.resources.getQuantityString(R.plurals.share_text, file.count, file.count)
                )
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return Intent.createChooser(
                send,
                context.getString(if (file.count == 1) R.string.share_chooser_one else R.string.share_chooser_many)
            )
        }

        /** Message d'un fichier illisible. */
        fun message(problem: ArchiveProblem): UiText = when (problem) {
            ArchiveProblem.NOT_RECIPES -> UiText.of(R.string.file_not_recipes)
            ArchiveProblem.NEWER_VERSION ->
                UiText.of(R.string.file_newer_version)
            ArchiveProblem.TOO_LARGE -> UiText.of(R.string.file_too_large)
            ArchiveProblem.EMPTY -> UiText.of(R.string.file_empty)
            ArchiveProblem.UNREADABLE -> UiText.of(R.string.file_unreadable)
        }
    }
}
