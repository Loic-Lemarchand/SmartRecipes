package com.smartrecipes.mobile.photos

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.remote.StorageDataSource
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.model.ImageCredit
import com.smartrecipes.shared.domain.model.ImageSource
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Issue d'une opération sur la photo d'une recette. */
sealed interface PhotoResult {
    data object Done : PhotoResult
    data class Failed(val message: UiText) : PhotoResult {
        constructor(id: Int) : this(UiText.of(id))
    }
}

/**
 * Photos des recettes (design §5.3) : chaque image est réduite (1600 px + miniature 480 px),
 * encodée en WebP et envoyée dans `recipe-images/{uid}/{recipeId}/…` ; la recette garde les
 * chemins (`image_path`, `thumb_path`), synchronisés comme le reste. L'ancienne photo est
 * supprimée. Sources : appareil photo, galerie, image de la page importée, photo libre (Openverse,
 * Wikipédia), illustration de l'IA (mode IA avancée). [busy] liste les recettes en cours de
 * traitement, pour l'UI.
 */
@Singleton
class RecipePhotos @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recipes: RecipeRepository,
    private val storage: StorageDataSource,
    private val currentUser: CurrentUserProvider,
    private val loader: RecipeImageLoader,
    private val recipeAi: RecipeAi,
    private val freeImages: FreeImageSearch
) {
    private val _busy = MutableStateFlow<Set<RecipeId>>(emptySet())
    val busy: StateFlow<Set<RecipeId>> = _busy.asStateFlow()

    /** Recettes dont l'illustration est en cours de génération par l'IA (attente plus longue). */
    private val _illustrating = MutableStateFlow<Set<RecipeId>>(emptySet())
    val illustrating: StateFlow<Set<RecipeId>> = _illustrating.asStateFlow()

    suspend fun setFromUri(recipeId: RecipeId, uri: Uri): PhotoResult = work(recipeId) {
        val bitmap = withContext(Dispatchers.IO) { ImageCodec.decode(context, uri, ImageCodec.PHOTO_MAX) }
            ?: return@work PhotoResult.Failed(R.string.photo_error_unreadable)
        store(recipeId, bitmap, ImageCredit(ImageSource.OWN))
    }

    suspend fun setFromBytes(
        recipeId: RecipeId,
        bytes: ByteArray,
        credit: ImageCredit = ImageCredit(ImageSource.OWN)
    ): PhotoResult = work(recipeId) {
        val bitmap = withContext(Dispatchers.Default) { ImageCodec.decode(bytes, ImageCodec.PHOTO_MAX) }
            ?: return@work PhotoResult.Failed(R.string.photo_error_unreadable)
        store(recipeId, bitmap, credit)
    }

    /** Photo du plat trouvée sur la page d'un import de lien (≤ 8 Mo, 10 s). */
    suspend fun setFromUrl(recipeId: RecipeId, url: String): PhotoResult {
        val bytes = withContext(Dispatchers.IO) { runCatching { download(url) }.getOrNull() }
            ?: return PhotoResult.Failed(R.string.photo_error_page_image)
        // Photo du site : gardée pour l'usage privé, jamais publiée dans la communauté (droits d'auteur).
        return setFromBytes(recipeId, bytes, ImageCredit(ImageSource.WEB, url = url))
    }

    /**
     * Photo libre choisie par l'utilisateur : l'original (souvent Flickr ou Wikimedia), sinon la
     * copie pleine taille d'Openverse. Crédit : auteur, licence et page de la photo chez sa source.
     */
    suspend fun setFromFreeImage(recipeId: RecipeId, image: FreeImage): PhotoResult = work(recipeId) {
        val bytes = withContext(Dispatchers.IO) {
            listOfNotNull(image.url, image.proxiedUrl).firstNotNullOfOrNull {
                runCatching { download(it, identified = true) }.getOrNull()
            }
        } ?: return@work PhotoResult.Failed(R.string.photo_error_free_unavailable)
        val bitmap = withContext(Dispatchers.Default) { ImageCodec.decode(bytes, ImageCodec.PHOTO_MAX) }
            ?: return@work PhotoResult.Failed(R.string.photo_error_unreadable)
        val credit = ImageCredit(
            ImageSource.FREE,
            author = image.creator,
            license = image.license,
            url = image.landingUrl ?: image.url
        )
        store(recipeId, bitmap, credit)
    }

    /** Image automatique d'un import : première photo libre de droits trouvée d'après le titre. */
    suspend fun freePhoto(recipeId: RecipeId): PhotoResult {
        val recipe = recipes.observeRecipe(recipeId).first()
            ?: return PhotoResult.Failed(R.string.error_recipe_not_found)
        val images = runCatching { freeImages.suggest(recipe).images }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
        for (image in images.take(AUTO_ATTEMPTS)) {
            val result = setFromFreeImage(recipeId, image)
            if (result is PhotoResult.Done) return result
        }
        return PhotoResult.Failed(R.string.photo_error_free_none)
    }

    /** Mode IA avancée : dessin simple, façon logo, généré d'après la recette. */
    suspend fun illustrate(recipeId: RecipeId): PhotoResult = try {
        _illustrating.update { it + recipeId }
        illustrateNow(recipeId)
    } finally {
        _illustrating.update { it - recipeId }
    }

    private suspend fun illustrateNow(recipeId: RecipeId): PhotoResult = work(recipeId) {
        val recipe = recipes.observeRecipe(recipeId).first()
            ?: return@work PhotoResult.Failed(R.string.error_recipe_not_found)
        val image = try {
            recipeAi.illustrate(recipe)
        } catch (e: ImportException) {
            AppLogger.warn("illustrate_failed cause=${e.importError::class.simpleName}")
            return@work PhotoResult.Failed(
                AiMessages.of(e.importError, noResult = R.string.photo_error_illustration)
            )
        }
        val bitmap = withContext(Dispatchers.Default) {
            image.svg?.let { ImageCodec.renderSvg(it) }
                ?: image.bytes?.let { ImageCodec.decode(it, ImageCodec.PHOTO_MAX) }
        } ?: return@work PhotoResult.Failed(R.string.photo_error_illustration_unreadable)
        store(recipeId, bitmap, ImageCredit(ImageSource.AI))
    }

    suspend fun remove(recipeId: RecipeId): PhotoResult = work(recipeId) {
        val recipe = recipes.observeRecipe(recipeId).first() ?: return@work PhotoResult.Done
        val old = listOfNotNull(recipe.imagePath, recipe.thumbPath)
        recipes.save(recipe.copy(imagePath = null, thumbPath = null, imageCredit = null))
        cleanUp(old)
        PhotoResult.Done
    }

    private suspend fun store(recipeId: RecipeId, bitmap: Bitmap, credit: ImageCredit): PhotoResult {
        val owner = currentUser.currentUserId() ?: return PhotoResult.Failed(R.string.error_sign_in_again)
        val (photo, thumb) = withContext(Dispatchers.Default) {
            val small = ImageCodec.scaleDown(bitmap, ImageCodec.THUMB_MAX)
            (ImageCodec.webp(bitmap) to ImageCodec.webp(small)).also {
                if (small !== bitmap) small.recycle()
                bitmap.recycle()
            }
        }
        val name = UUID.randomUUID().toString()
        val photoPath = "$owner/$recipeId/$name.webp"
        val thumbPath = "$owner/$recipeId/${name}_thumb.webp"
        try {
            storage.upload(photoPath, photo)
            storage.upload(thumbPath, thumb)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("photo_upload_failed type=${e::class.simpleName}")
            return PhotoResult.Failed(R.string.photo_error_upload)
        }
        loader.remember(photoPath, photo)
        loader.remember(thumbPath, thumb)
        // Relire la recette : elle a pu changer pendant l'envoi.
        val recipe = recipes.observeRecipe(recipeId).first()
            ?: return PhotoResult.Failed(R.string.error_recipe_not_found)
        val old = listOfNotNull(recipe.imagePath, recipe.thumbPath)
        recipes.save(recipe.copy(imagePath = photoPath, thumbPath = thumbPath, imageCredit = credit))
        cleanUp(old)
        return PhotoResult.Done
    }

    /** Recette supprimée : ses images n'ont plus de raison d'être (best effort). */
    suspend fun deleteFilesOf(recipe: Recipe) = cleanUp(listOfNotNull(recipe.imagePath, recipe.thumbPath))

    private suspend fun cleanUp(paths: List<String>) {
        if (paths.isEmpty()) return
        paths.forEach(loader::forget)
        runCatching { storage.delete(paths) }.onFailure { AppLogger.warn("photo_delete_failed") }
    }

    private suspend fun work(recipeId: RecipeId, block: suspend () -> PhotoResult): PhotoResult {
        _busy.update { it + recipeId }
        return try {
            block()
        } finally {
            _busy.update { it - recipeId }
        }
    }

    /**
     * [identified] : photos libres (Wikimedia exige une application identifiée) ; les photos d'une
     * page importée gardent l'identité par défaut, que certains sites préfèrent.
     */
    private fun download(url: String, identified: Boolean = false): ByteArray? {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.instanceFollowRedirects = true
        if (identified) connection.setRequestProperty("User-Agent", PhotoHttp.USER_AGENT)
        return try {
            if (connection.responseCode !in HTTP_OK_RANGE) return null
            if (connection.contentType?.startsWith("image/") == false) return null
            connection.inputStream.use { input ->
                val bytes = input.readNBytesCompat(MAX_DOWNLOAD_BYTES + 1)
                bytes.takeIf { it.size <= MAX_DOWNLOAD_BYTES }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        var total = 0
        while (total < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - total))
            if (read < 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000
        const val MAX_DOWNLOAD_BYTES = 8 * 1024 * 1024
        const val BUFFER = 16 * 1024
        const val AUTO_ATTEMPTS = 3
        val HTTP_OK_RANGE = 200..299
    }
}
