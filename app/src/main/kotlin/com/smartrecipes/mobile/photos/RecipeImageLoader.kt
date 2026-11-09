package com.smartrecipes.mobile.photos

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.smartrecipes.shared.data.remote.StorageDataSource
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Chemin d'une image publique de la communauté (bucket `community-images`), pour [RecipeImageLoader]. */
fun communityImage(path: String?): String? = path?.let { "${RecipeImageLoader.COMMUNITY_PREFIX}$it" }

/**
 * Images des recettes (bucket privé `recipe-images`, ou public `community-images` pour un chemin
 * [communityImage]) : mémoire, puis cache disque, puis téléchargement. Un chemin ne change jamais de
 * contenu (nouveau nom à chaque photo), le cache n'a donc pas besoin d'expirer. Hors ligne, une
 * image déjà vue reste affichée.
 */
@Singleton
class RecipeImageLoader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storage: StorageDataSource,
    private val community: CommunityRepository
) {
    private val memory = LruCache<String, ImageBitmap>(MEMORY_ENTRIES)
    private val dir: File get() = File(context.cacheDir, DIR).apply { mkdirs() }
    private val downloads = Mutex()

    fun cached(path: String): ImageBitmap? = memory.get(path)

    /** Déconnexion (2026-11-08) : les photos du compte ne restent pas sur le téléphone. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        downloads.withLock {
            memory.evictAll()
            File(context.cacheDir, DIR).deleteRecursively()
        }
    }

    suspend fun load(path: String): ImageBitmap? {
        memory.get(path)?.let { return it }
        return withContext(Dispatchers.IO) {
            val file = file(path) ?: return@withContext null
            BitmapFactory.decodeFile(file.path)?.asImageBitmap()?.also { memory.put(path, it) }
        }
    }

    /** Octets de l'image (cache disque, sinon téléchargement) ; null si indisponible. */
    suspend fun bytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        file(path)?.let { runCatching { it.readBytes() }.getOrNull() }
    }

    private suspend fun file(path: String): File? {
        val file = File(dir, key(path))
        if (!file.isFile) {
            downloads.withLock {
                if (!file.isFile) {
                    try {
                        file.writeBytes(fetch(path))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                        AppLogger.warn("recipe_image_download_failed type=${e::class.simpleName}")
                    }
                }
            }
        }
        return file.takeIf { it.isFile }
    }

    /** Image tout juste envoyée : gardée localement pour ne pas la retélécharger. */
    fun remember(path: String, bytes: ByteArray) {
        runCatching { File(dir, key(path)).writeBytes(bytes) }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.let { memory.put(path, it) }
    }

    fun forget(path: String) {
        memory.remove(path)
        File(dir, key(path)).delete()
    }

    private fun key(path: String): String =
        MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) } + ".webp"

    private suspend fun fetch(path: String): ByteArray = if (path.startsWith(COMMUNITY_PREFIX)) {
        downloadPublic(community.publicImageUrl(path.removePrefix(COMMUNITY_PREFIX)))
    } else {
        storage.download(path)
    }

    private fun downloadPublic(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        try {
            check(connection.responseCode in HTTP_OK) { "http_${connection.responseCode}" }
            return connection.inputStream.use { input ->
                val bytes = input.readBytes()
                check(bytes.size <= MAX_PUBLIC_BYTES) { "too_large" }
                bytes
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val COMMUNITY_PREFIX = "community:"
        private const val DIR = "recipe-images"
        private const val MEMORY_ENTRIES = 80
        private const val TIMEOUT_MILLIS = 10_000
        private const val MAX_PUBLIC_BYTES = 3 * 1024 * 1024
        private val HTTP_OK = 200..299
    }
}
