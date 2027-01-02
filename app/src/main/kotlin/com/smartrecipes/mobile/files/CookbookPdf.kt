package com.smartrecipes.mobile.files

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.RecipeImageLoader
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepQuantities
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Un bloc de texte d'une recette dans le livre imprimable. */
sealed interface CookbookBlock {
    data class Title(val text: String) : CookbookBlock
    data class Meta(val text: String) : CookbookBlock
    data class Heading(val text: String) : CookbookBlock
    data class Line(val text: String) : CookbookBlock
    data class Step(val number: Int, val text: String) : CookbookBlock
}

/** Libellés traduits utilisés dans le livre (fournis par l'application, testables sans Android). */
data class CookbookLabels(
    val ingredients: String,
    val steps: String,
    val notes: String,
    val servings: (Int) -> String,
    val minutes: (Int) -> String
)

/** Contenu d'une recette dans le livre : titre, repères, ingrédients (groupés), étapes numérotées, notes. */
object CookbookText {
    fun blocks(recipe: Recipe, labels: CookbookLabels): List<CookbookBlock> = buildList {
        add(CookbookBlock.Title(recipe.title))
        val total = recipe.totalTimeMin ?: listOfNotNull(recipe.prepTimeMin, recipe.cookTimeMin).sum().takeIf { it > 0 }
        listOfNotNull(recipe.servings?.let(labels.servings), total?.let(labels.minutes))
            .takeIf { it.isNotEmpty() }
            ?.let { add(CookbookBlock.Meta(it.joinToString(" · "))) }
        recipe.description?.takeIf { it.isNotBlank() }?.let { add(CookbookBlock.Meta(it.trim())) }
        if (recipe.ingredients.isNotEmpty()) {
            add(CookbookBlock.Heading(labels.ingredients))
            var group: String? = null
            recipe.ingredients.sortedBy { it.position }.forEach { ingredient ->
                val ingredientGroup = ingredient.group
                if (ingredientGroup != null && ingredientGroup != group) add(CookbookBlock.Heading(ingredientGroup))
                group = ingredientGroup
                val quantity = IngredientText.quantity(ingredient, UnitSystem.METRIC)
                val text = listOf(quantity, ingredient.name, ingredient.note?.let { "($it)" }.orEmpty())
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                add(CookbookBlock.Line("• $text"))
            }
        }
        if (recipe.steps.isNotEmpty()) {
            add(CookbookBlock.Heading(labels.steps))
            recipe.steps.sortedBy { it.position }.forEachIndexed { i, step ->
                add(
                    CookbookBlock.Step(i + 1, StepQuantities.text(recipe, step))
                )
            }
        }
        recipe.notes?.lines()?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { notes ->
            add(CookbookBlock.Heading(labels.notes))
            notes.forEach { add(CookbookBlock.Line(it.trim())) }
        }
    }
}

/**
 * Livre de recettes imprimable (2026-12-07, #15 de l'étude) : une collection en PDF A4, page de
 * titre puis une recette par page (photo, ingrédients, étapes), numéros de page. Fait sur le
 * téléphone (PdfDocument d'Android), sans réseau sauf pour les photos pas encore en cache.
 */
@Singleton
class CookbookPdf @Inject constructor(
    @ApplicationContext private val context: Context,
    private val images: RecipeImageLoader
) {
    suspend fun write(title: String, recipes: List<Recipe>): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, EXPORTS).apply { mkdirs() }
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "Faitout" }
        val file = File(dir, "$safe.pdf")
        val labels = CookbookLabels(
            ingredients = context.getString(R.string.cookbook_ingredients),
            steps = context.getString(R.string.cookbook_steps),
            notes = context.getString(R.string.recipe_notes),
            servings = { context.resources.getQuantityString(R.plurals.cookbook_servings, it, it) },
            minutes = { context.getString(R.string.cookbook_minutes, it) }
        )
        val doc = PdfDocument()
        try {
            val writer = Writer(doc)
            writer.cover(
                title,
                context.resources.getQuantityString(R.plurals.recipes_count, recipes.size, recipes.size)
            )
            for (recipe in recipes) {
                writer.newPage()
                val photo = (recipe.imagePath ?: recipe.thumbPath)?.let { path ->
                    runCatching { images.bytes(path) }.getOrNull()?.let { decode(it) }
                }
                for (block in CookbookText.blocks(recipe, labels)) {
                    writer.block(block)
                    if (block is CookbookBlock.Title && photo != null) writer.photo(photo)
                }
                photo?.recycle()
            }
            writer.finish()
            file.outputStream().use(doc::writeTo)
        } finally {
            doc.close()
        }
        file
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PHOTO_MAX_PX) sample *= 2
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    /** Mise en page : blocs de texte les uns sous les autres, nouvelle page quand la place manque. */
    private inner class Writer(private val doc: PdfDocument) {
        private var page: PdfDocument.Page? = null
        private var number = 0
        private var y = 0f
        private val ink = Color.rgb(0x24, 0x11, 0x0A)
        private val soft = Color.rgb(0x6D, 0x54, 0x46)
        private val brown = Color.rgb(0x5C, 0x1A, 0x0B)
        private val title = paint(TITLE_SIZE, ink, bold = true)
        private val meta = paint(META_SIZE, soft)
        private val heading = paint(HEADING_SIZE, brown, bold = true)
        private val body = paint(BODY_SIZE, ink)
        private val footer = paint(FOOTER_SIZE, soft)
        private val width = (PAGE_WIDTH - 2 * MARGIN).toInt()

        fun cover(name: String, count: String) {
            newPage()
            y = PAGE_HEIGHT / 3f
            text(name, paint(COVER_SIZE, brown, bold = true), after = 12f)
            text(count, meta, after = 8f)
            text("Faitout", meta, after = 0f)
        }

        fun newPage() {
            finishPage()
            number += 1
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, number).create())
            y = MARGIN
        }

        fun finish() = finishPage()

        fun block(block: CookbookBlock) = when (block) {
            is CookbookBlock.Title -> text(block.text, title, after = 6f)
            is CookbookBlock.Meta -> text(block.text, meta, after = 6f)
            is CookbookBlock.Heading -> text(block.text, heading, before = 10f, after = 4f, keepWithNext = 40f)
            is CookbookBlock.Line -> text(block.text, body, after = 2f)
            is CookbookBlock.Step -> text("${block.number}. ${block.text}", body, after = 6f)
        }

        fun photo(bitmap: Bitmap) {
            val height = minOf(PHOTO_HEIGHT, width * bitmap.height / bitmap.width.toFloat())
            val drawWidth = height * bitmap.width / bitmap.height
            if (y + height > PAGE_HEIGHT - MARGIN) newPage()
            canvas().drawBitmap(bitmap, null, RectF(MARGIN, y, MARGIN + drawWidth, y + height), null)
            y += height + 10f
        }

        private fun text(value: String, paint: TextPaint, before: Float = 0f, after: Float, keepWithNext: Float = 0f) {
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .build()
            y += before
            if (y + minOf(layout.height.toFloat(), LINE_GUARD) + keepWithNext > PAGE_HEIGHT - MARGIN) newPage()
            // Paragraphe plus long que la place restante : ligne par ligne, à cheval sur deux pages.
            for (line in 0 until layout.lineCount) {
                val lineHeight = (layout.getLineBottom(line) - layout.getLineTop(line)).toFloat()
                if (y + lineHeight > PAGE_HEIGHT - MARGIN) newPage()
                val c = canvas()
                c.save()
                c.translate(MARGIN, y - layout.getLineTop(line))
                c.clipRect(0f, layout.getLineTop(line).toFloat(), width.toFloat(), layout.getLineBottom(line).toFloat())
                layout.draw(c)
                c.restore()
                y += lineHeight
            }
            y += after
        }

        private fun canvas(): Canvas {
            if (page == null) newPage()
            return requireNotNull(page).canvas
        }

        private fun finishPage() {
            val current = page ?: return
            if (number > 1) {
                val label = number.toString()
                current.canvas.drawText(
                    label,
                    PAGE_WIDTH / 2f - footer.measureText(label) / 2,
                    PAGE_HEIGHT - 24f,
                    footer
                )
            }
            doc.finishPage(current)
            page = null
        }

        private fun paint(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    companion object {
        private const val EXPORTS = "exports"
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN = 48f
        private const val COVER_SIZE = 30f
        private const val TITLE_SIZE = 22f
        private const val HEADING_SIZE = 14f
        private const val META_SIZE = 11f
        private const val BODY_SIZE = 11.5f
        private const val FOOTER_SIZE = 9f
        private const val PHOTO_HEIGHT = 220f
        private const val PHOTO_MAX_PX = 1200
        private const val LINE_GUARD = 60f
        private const val PDF = "application/pdf"
        private const val AUTHORITY_SUFFIX = ".files"

        /** Partage du PDF (messagerie, e-mail, impression…). */
        fun shareIntent(context: Context, file: File): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY_SUFFIX", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = PDF
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return Intent.createChooser(send, file.nameWithoutExtension)
        }
    }
}
