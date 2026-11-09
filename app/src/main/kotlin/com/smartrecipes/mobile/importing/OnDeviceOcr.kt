package com.smartrecipes.mobile.importing

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lecture des photos de recette SUR le téléphone (ML Kit, demandé le 2026-11-07) : pages d'un
 * livre, fiche imprimée, captures d'écran. Si le texte lu ressemble à une recette, l'import passe
 * par le texte (≈ 5 fois moins cher, photos jamais envoyées) ; sinon (écriture manuscrite, photo
 * floue, services Google Play absents) les images partent à l'IA comme avant.
 *
 * Corrigé le 2026-11-08 (« l'OCR ne marche pas du tout ») :
 * - le modèle est fourni par les services Google Play ; installée hors du Play Store, l'application
 *   ne l'obtient qu'au premier usage et chaque lecture échouait tant qu'il n'était pas téléchargé.
 *   Il est maintenant demandé au démarrage ([prefetch]) et attendu (borné) à la première lecture ;
 * - les blocs sont remis dans l'ordre de lecture d'une page en colonnes (livres de cuisine :
 *   ingrédients à gauche, étapes à droite), au lieu de l'ordre de détection qui les mélangeait.
 */
@Singleton
class OnDeviceOcr @Inject constructor(@ApplicationContext private val context: Context) {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Demande le téléchargement du modèle (sans attendre), au démarrage de l'application. */
    fun prefetch() {
        runCatching {
            ModuleInstall.getClient(context)
                .installModules(ModuleInstallRequest.newBuilder().addApi(recognizer).build())
                .addOnFailureListener { AppLogger.warn("ocr_model_request_failed type=${it::class.simpleName}") }
        }.onFailure { AppLogger.warn("ocr_model_request_unavailable type=${it::class.simpleName}") }
    }

    /** Texte des [jpegs] dans l'ordre, pages séparées par une ligne vide ; null s'il est inutilisable. */
    suspend fun recipeText(jpegs: List<ByteArray>): String? = withContext(Dispatchers.Default) {
        try {
            val pages = jpegs.mapIndexed { index, jpeg ->
                val page = readPage(jpeg) ?: return@withContext null
                AppLogger.info("ocr_page index=$index blocks=${page.textBlocks.size} chars=${page.text.length}")
                ReadingOrder.text(page.textBlocks.map { OcrBlock(it.boundingBox, it.text) })
            }
            val text = pages.joinToString("\n\n").trim()
            val verdict = OcrQuality.verdict(text)
            AppLogger.info("ocr_result pages=${jpegs.size} chars=${text.length} verdict=$verdict")
            text.takeIf { verdict == OcrQuality.Verdict.OK }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("on_device_ocr_failed type=${e::class.simpleName}", e)
            null
        }
    }

    /** Une page ; si le modèle est en cours de téléchargement, réessaie quelques secondes. */
    private suspend fun readPage(jpeg: ByteArray): Text? {
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            return withTimeoutOrNull(MODEL_WAIT_MS) {
                var result: Text? = null
                while (result == null) {
                    try {
                        result = recognizer.process(image).await()
                    } catch (e: MlKitException) {
                        if (e.errorCode != MlKitException.UNAVAILABLE) throw e
                        AppLogger.info("ocr_model_downloading")
                        prefetch()
                        delay(RETRY_MS)
                    }
                }
                result
            }.also { if (it == null) AppLogger.warn("ocr_model_not_ready") }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val MODEL_WAIT_MS = 20_000L
        const val RETRY_MS = 1_500L
    }
}

/** Bloc de texte détecté et sa position sur la page (null : position inconnue). */
data class OcrBlock(val box: Rect?, val text: String)

/**
 * Ordre de lecture d'une page : de haut en bas par bandes séparées par les blocs pleine largeur
 * (titre, encadré), et dans chaque bande colonne par colonne, de gauche à droite.
 */
object ReadingOrder {
    private const val FULL_WIDTH = 0.6
    private const val SAME_COLUMN = 0.5

    fun text(blocks: List<OcrBlock>): String = order(blocks).joinToString("\n") { it.text.trim() }

    fun order(blocks: List<OcrBlock>): List<OcrBlock> {
        val placed = blocks.filter { it.box != null && it.text.isNotBlank() }
        if (placed.size < 2) return blocks.filter { it.text.isNotBlank() }
        val left = placed.minOf { it.box!!.left }
        val right = placed.maxOf { it.box!!.right }
        val pageWidth = (right - left).coerceAtLeast(1)
        val result = mutableListOf<OcrBlock>()
        var band = mutableListOf<OcrBlock>()
        placed.sortedBy { it.box!!.top }.forEach { block ->
            if (block.box!!.width() >= FULL_WIDTH * pageWidth) {
                result += columns(band)
                band = mutableListOf()
                result += block
            } else {
                band += block
            }
        }
        result += columns(band)
        // Blocs sans position (rare) : à la fin, dans l'ordre reçu.
        return result + blocks.filter { it.box == null && it.text.isNotBlank() }
    }

    /** Regroupe les blocs d'une bande en colonnes (recouvrement horizontal), gauche → droite. */
    private fun columns(band: List<OcrBlock>): List<OcrBlock> {
        val columns = mutableListOf<MutableList<OcrBlock>>()
        band.sortedBy { it.box!!.left }.forEach { block ->
            val target = columns.firstOrNull { column -> column.any { overlaps(it.box!!, block.box!!) } }
            if (target != null) target += block else columns += mutableListOf(block)
        }
        return columns.sortedBy { column -> column.minOf { it.box!!.left } }
            .flatMap { column -> column.sortedBy { it.box!!.top } }
    }

    private fun overlaps(a: Rect, b: Rect): Boolean {
        val shared = minOf(a.right, b.right) - maxOf(a.left, b.left)
        return shared > SAME_COLUMN * minOf(a.width(), b.width())
    }
}

/** Le texte lu suffit-il pour un import texte ? Assez long, sur plusieurs lignes, surtout des lettres. */
object OcrQuality {
    private const val MIN_CHARS = 120
    private const val MIN_LINES = 6
    private const val MIN_LETTER_SHARE = 0.55

    enum class Verdict { OK, TOO_SHORT, TOO_FEW_LINES, TOO_FEW_LETTERS }

    fun looksLikeRecipe(text: String): Boolean = verdict(text) == Verdict.OK

    fun verdict(text: String): Verdict {
        val trimmed = text.trim()
        if (trimmed.length < MIN_CHARS) return Verdict.TOO_SHORT
        if (trimmed.lines().count { it.isNotBlank() } < MIN_LINES) return Verdict.TOO_FEW_LINES
        val visible = trimmed.filterNot(Char::isWhitespace)
        val share = visible.count(Char::isLetter).toDouble() / visible.length
        return if (share >= MIN_LETTER_SHARE) Verdict.OK else Verdict.TOO_FEW_LETTERS
    }
}
