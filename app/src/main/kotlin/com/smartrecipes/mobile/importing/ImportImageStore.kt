package com.smartrecipes.mobile.importing

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Taille des images envoyées à l'IA : assez grandes pour lire le texte d'une page de livre ou d'une
 * longue capture d'écran (côté long ≤ 2048 px, côté court ≤ 1536 px), sans jamais agrandir.
 */
object ImageSizing {
    /** Images par import ; l'IA les reçoit par lots de 6 (`ImageBatches`). */
    const val MAX_IMAGES = 30

    /** Images clés gardées d'une vidéo. */
    const val MAX_VIDEO_IMAGES = 12
    const val MAX_LONG = 2048
    const val MAX_SHORT = 1536
    const val JPEG_QUALITY = 82

    fun target(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val scale = minOf(1.0, MAX_LONG.toDouble() / max(width, height), MAX_SHORT.toDouble() / min(width, height))
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    /** Plus grand sous-échantillonnage (puissance de 2) qui reste au-dessus de la cible. */
    fun sampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight) sample *= 2
        return sample
    }
}

/**
 * Images d'un import photo ou captures d'écran (design §10.1). Chaque image choisie est réduite et
 * recompressée en JPEG dans le stockage privé de l'application ; la tâche de cuisson garde la
 * liste des chemins jusqu'à ce que la recette soit prête (ou la tâche supprimée).
 */
@Singleton
class ImportImageStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val dir: File get() = File(context.filesDir, DIR).apply { mkdirs() }
    private val captures: File get() = File(context.cacheDir, CAPTURES).apply { mkdirs() }

    /** Copie réduite de [uri] (galerie, appareil photo) ; null si l'image est illisible. */
    suspend fun add(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { compress(uri) }
            .onFailure { AppLogger.warn("import_image_unreadable type=${it::class.simpleName}") }
            .getOrNull()
    }

    /**
     * Images clés d'une vidéo partagée ([VideoFrames]) : lues une à une, les presque identiques
     * écartées, au plus [ImageSizing.MAX_VIDEO_IMAGES], réduites comme des photos. Vide si illisible.
     */
    suspend fun addVideoFrames(uri: Uri): List<String> = withContext(Dispatchers.IO) {
        runCatching { videoFrames(uri) }
            .onFailure { AppLogger.warn("import_video_unreadable type=${it::class.simpleName}") }
            .getOrDefault(emptyList())
    }

    private fun videoFrames(uri: Uri): List<String> {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val (targetWidth, targetHeight) = if (width > 0 && height > 0) ImageSizing.target(width, height) else 0 to 0
            val kept = mutableListOf<String>()
            var lastSignature: IntArray? = null
            for (ms in VideoFrames.positions(duration)) {
                val frame = frameAt(retriever, ms * MICROS_PER_MILLI, targetWidth, targetHeight) ?: continue
                val signature = signature(frame)
                val previous = lastSignature
                if (previous == null || VideoFrames.difference(previous, signature) >= VIDEO_DIFFERENCE) {
                    kept += saveFrame(frame)
                    lastSignature = signature
                }
                frame.recycle()
            }
            val chosen = VideoFrames.spread(kept, ImageSizing.MAX_VIDEO_IMAGES)
            delete(kept - chosen.toSet())
            return chosen
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun frameAt(retriever: MediaMetadataRetriever, timeUs: Long, width: Int, height: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && width > 0 && height > 0) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, height)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }

    /** Vignette 16 × 16 en niveaux de gris, pour écarter les images presque identiques. */
    private fun signature(frame: Bitmap): IntArray {
        val size = VideoFrames.SIGNATURE_SIZE
        val small = Bitmap.createScaledBitmap(frame, size, size, true)
        val pixels = IntArray(size * size).also { small.getPixels(it, 0, size, 0, 0, size, size) }
        if (small !== frame) small.recycle()
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            (Color.red(p) * RED + Color.green(p) * GREEN + Color.blue(p) * BLUE).roundToInt()
        }
    }

    private fun saveFrame(frame: Bitmap): String {
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { frame.compress(Bitmap.CompressFormat.JPEG, ImageSizing.JPEG_QUALITY, it) }
        return file.absolutePath
    }

    /** Fichier où l'appareil photo enregistre la prise de vue (partagé par le FileProvider). */
    fun newCapture(): Uri {
        val file = File(captures, "${UUID.randomUUID()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY_SUFFIX", file)
    }

    /** Prise de vue terminée : réduite vers les images d'import, le fichier brut est supprimé. */
    suspend fun addCapture(uri: Uri): String? = add(uri).also { discardCapture(uri) }

    fun discardCapture(uri: Uri) {
        uri.lastPathSegment?.let { File(captures, File(it).name).delete() }
    }

    /** Contenu des images de [input] (un chemin par ligne) ; null si l'une a disparu. */
    suspend fun read(input: String): List<ByteArray>? = withContext(Dispatchers.IO) {
        val files = paths(input).map(::File)
        if (files.isEmpty() || files.any { !it.isOwned() || !it.isFile }) null else files.map { it.readBytes() }
    }

    /** Copies des images [paths], pour une autre cuisson ; celles qui ont disparu sont ignorées. */
    suspend fun copy(paths: List<String>): List<String> = withContext(Dispatchers.IO) {
        paths.map(::File).filter { it.isOwned() && it.isFile }.map { source ->
            source.copyTo(File(dir, "${UUID.randomUUID()}.jpg")).absolutePath
        }
    }

    /** Supprime les images listées (seulement celles de ce dossier). */
    fun delete(paths: List<String>) {
        paths.map(::File).filter { it.isOwned() }.forEach { it.delete() }
    }

    fun delete(input: String) = delete(paths(input))

    private fun File.isOwned(): Boolean = canonicalFile.parentFile == dir.canonicalFile

    private fun compress(uri: Uri): String {
        val resolver = context.contentResolver
        fun <T> open(read: (InputStream) -> T): T =
            requireNotNull(resolver.openInputStream(uri)) { "unreadable" }.use(read)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open { BitmapFactory.decodeStream(it, null, bounds) }
        val (width, height) = bounds.outWidth to bounds.outHeight
        require(width > 0 && height > 0) { "not_an_image" }
        val rotation = runCatching { open(::exifRotation) }.getOrDefault(0)

        val (targetWidth, targetHeight) = ImageSizing.target(width, height)
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizing.sampleSize(width, height, targetWidth, targetHeight)
        }
        val decoded = requireNotNull(open { BitmapFactory.decodeStream(it, null, options) }) { "undecodable" }
        val matrix = Matrix().apply {
            postScale(targetWidth / decoded.width.toFloat(), targetHeight / decoded.height.toFloat())
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val scaled = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        // Une capture PNG transparente deviendrait noire en JPEG : fond blanc.
        val opaque = if (scaled.hasAlpha()) onWhite(scaled) else scaled

        val file = File(dir, "${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { opaque.compress(Bitmap.CompressFormat.JPEG, ImageSizing.JPEG_QUALITY, it) }
        listOf(decoded, scaled, opaque).distinct().forEach(Bitmap::recycle)
        return file.absolutePath
    }

    private fun onWhite(source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(result).apply {
            drawColor(Color.WHITE)
            drawBitmap(source, 0f, 0f, null)
        }
        return result
    }

    // minSdk 26 : l'ExifInterface du système lit un flux et n'a plus les défauts des anciennes versions.
    @SuppressLint("ExifInterface")
    private fun exifRotation(stream: InputStream): Int =
        when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }

    companion object {
        private const val MICROS_PER_MILLI = 1_000L
        private const val VIDEO_DIFFERENCE = 12
        private const val RED = 0.299
        private const val GREEN = 0.587
        private const val BLUE = 0.114
        private const val DIR = "import-images"
        private const val CAPTURES = "captures"
        private const val AUTHORITY_SUFFIX = ".files"

        /** Chemins d'une tâche d'import d'images (un par ligne). */
        fun paths(input: String): List<String> = input.lines().map { it.trim() }.filter { it.isNotEmpty() }

        /** Miniature d'une image d'import (côté long ≈ [maxPx]) ; null si le fichier a disparu. */
        fun thumbnail(path: String, maxPx: Int): ImageBitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull()
    }
}
