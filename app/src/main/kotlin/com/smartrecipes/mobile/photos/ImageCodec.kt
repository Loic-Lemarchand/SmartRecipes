package com.smartrecipes.mobile.photos

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.caverock.androidsvg.SVG
import com.smartrecipes.mobile.importing.ImageSizing
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Décodage réduit (sous-échantillonnage, rotation EXIF) et encodage des images : JPEG pour les
 * images d'import, WebP pour les photos de recettes (seul format accepté par le bucket).
 */
object ImageCodec {

    /** Taille d'une photo de recette : côté long 1600 px ; miniature : 480 px. */
    const val PHOTO_MAX = 1600
    const val THUMB_MAX = 480
    private const val WEBP_QUALITY = 80
    private const val SVG_SIZE = 1024

    /** Image lue depuis [uri] (galerie, appareil photo, partage), réduite à [maxLong] × [maxShort]. */
    fun decode(context: Context, uri: Uri, maxLong: Int, maxShort: Int = maxLong): Bitmap? {
        val resolver = context.contentResolver
        return decode({ resolver.openInputStream(uri) }, maxLong, maxShort)
    }

    /** Image lue depuis des octets (réponse de l'IA, image d'une page web). */
    fun decode(bytes: ByteArray, maxLong: Int, maxShort: Int = maxLong): Bitmap? =
        decode({ ByteArrayInputStream(bytes) }, maxLong, maxShort)

    private fun decode(open: () -> InputStream?, maxLong: Int, maxShort: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Lecture des dimensions seules : decodeStream renvoie toujours null dans ce mode, ce n'est
        // pas une erreur (seul un flux absent en est une).
        val boundsStream = open() ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        val (width, height) = bounds.outWidth to bounds.outHeight
        if (width <= 0 || height <= 0) return null
        val rotation = runCatching { open()?.use(::exifRotation) ?: 0 }.getOrDefault(0)
        val scale = minOf(1.0, maxLong.toDouble() / max(width, height), maxShort.toDouble() / min(width, height))
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizing.sampleSize(width, height, targetWidth, targetHeight)
        }
        val decoded = open()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val matrix = Matrix().apply {
            postScale(targetWidth / decoded.width.toFloat(), targetHeight / decoded.height.toFloat())
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val result = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (result !== decoded) decoded.recycle()
        result
    }.getOrNull()

    /** Réduit [bitmap] pour que son côté long ne dépasse pas [maxSide] (copie, l'original reste). */
    fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }

    @Suppress("DEPRECATION") // WEBP_LOSSY n'existe qu'à partir d'Android 11
    fun webp(bitmap: Bitmap, quality: Int = WEBP_QUALITY): ByteArray {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(format, quality, out)
            out.toByteArray()
        }
    }

    /** Dessin SVG de l'IA (repli des illustrations) rendu en image carrée de [size] px. */
    fun renderSvg(svg: String, size: Int = SVG_SIZE): Bitmap? = runCatching {
        val document = SVG.getFromString(svg)
        document.documentWidth = size.toFloat()
        document.documentHeight = size.toFloat()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            document.renderToCanvas(this)
        }
        bitmap
    }.getOrNull()

    fun jpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val opaque = if (bitmap.hasAlpha()) onWhite(bitmap) else bitmap
        return ByteArrayOutputStream().use { out ->
            opaque.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (opaque !== bitmap) opaque.recycle()
            out.toByteArray()
        }
    }

    /** Une image transparente deviendrait noire en JPEG : fond blanc. */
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
}
