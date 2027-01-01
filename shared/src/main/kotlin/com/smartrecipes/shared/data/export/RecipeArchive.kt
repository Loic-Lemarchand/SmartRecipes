package com.smartrecipes.shared.data.export

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UserId
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.TextNormalization
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Ingrédient d'un fichier de recettes. [unit] : code du catalogue, sinon [customUnit] tel quel. */
@Serializable
data class ArchivedIngredient(
    val name: String,
    val group: String? = null,
    val quantity: Double? = null,
    @SerialName("quantity_max") val quantityMax: Double? = null,
    val unit: String? = null,
    @SerialName("custom_unit") val customUnit: String? = null,
    val note: String? = null,
    @SerialName("original_text") val originalText: String? = null
)

@Serializable
data class ArchivedStep(
    val text: String,
    @SerialName("timer_seconds") val timerSeconds: Int? = null
)

/**
 * Recette telle qu'écrite dans `recipes.json` : le contenu seulement (ni identifiants, ni
 * propriétaire, ni historique de cuisson). [photo] : nom de l'image dans l'archive.
 */
@Serializable
data class ArchivedRecipe(
    val title: String,
    val description: String? = null,
    val notes: String? = null,
    val servings: Int? = null,
    @SerialName("prep_time_min") val prepTimeMin: Int? = null,
    @SerialName("cook_time_min") val cookTimeMin: Int? = null,
    @SerialName("total_time_min") val totalTimeMin: Int? = null,
    val difficulty: String? = null,
    val cuisine: String? = null,
    val language: String? = null,
    val tags: List<String> = emptyList(),
    @SerialName("diet_flags") val dietFlags: List<String> = emptyList(),
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("source_name") val sourceName: String? = null,
    val photo: String? = null,
    val ingredients: List<ArchivedIngredient> = emptyList(),
    val steps: List<ArchivedStep> = emptyList()
)

/** Recette d'un fichier, avec sa photo (octets WebP ou JPEG) si elle en a une. */
class SharedRecipe(val recipe: ArchivedRecipe, val photo: ByteArray?)

/** Pourquoi un fichier n'a pas pu être lu. */
enum class ArchiveProblem {
    /** Pas un fichier de recettes SmartRecipes (ou fichier abîmé). */
    NOT_RECIPES,

    /** Écrit par une version plus récente de l'application. */
    NEWER_VERSION,
    TOO_LARGE,

    /** Fichier valide, mais aucune recette lisible. */
    EMPTY,

    /** Le fichier n'a pas pu être ouvert (droits, fichier supprimé). */
    UNREADABLE
}

class RecipeArchiveException(val problem: ArchiveProblem) : Exception(problem.name)

/**
 * Fichier de recettes partagé entre utilisateurs, en privé (« Exporter » / « Importer un fichier ») :
 * une archive ZIP d'extension `.smartrecipes` contenant `recipes.json` (format, version, recettes)
 * et les photos dans `photos/`. La lecture borne les tailles (archive piégée) et nettoie chaque
 * champ selon les contraintes de la base, pour que la recette importée se synchronise sans erreur.
 */
object RecipeArchive {
    const val EXTENSION = ".smartrecipes"
    const val MIME_TYPE = "application/zip"
    const val FORMAT = "smartrecipes/recipes"
    const val VERSION = 1

    /** Recettes par fichier, à l'export comme à l'import (au-delà, le fichier est refusé, jamais tronqué). */
    const val MAX_RECIPES = 1000

    /** Au-delà, l'export emporte les miniatures (480 px) plutôt que les photos : fichier léger. */
    const val FULL_PHOTOS_MAX = 20

    private const val MANIFEST = "recipes.json"
    private const val PHOTOS = "photos/"
    private const val MAX_MANIFEST_BYTES = 8 * 1024 * 1024
    private const val MAX_PHOTO_BYTES = 4 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 96 * 1024 * 1024
    private const val MAX_ENTRIES = MAX_RECIPES * 2 + 8
    private const val BUFFER = 16 * 1024
    private const val FILE_NAME_MAX = 60

    private const val TITLE_MAX = 200
    private const val DESCRIPTION_MAX = 4000
    private const val NOTES_MAX = 4000
    private const val SERVINGS = 1
    private const val SERVINGS_MAX = 100
    private const val TIME_MAX = 10_080
    private const val CUISINE_MAX = 60
    private const val TAGS_MAX = 30
    private const val TAG_MAX = 40
    private const val SOURCE_URL_MAX = 2048
    private const val SOURCE_NAME_MAX = 200
    private const val INGREDIENTS_MAX = 150
    private const val NAME_MAX = 200
    private const val GROUP_MAX = 80
    private const val UNIT_MAX = 20
    private const val NOTE_MAX = 500
    private const val QUANTITY_MAX = 100_000.0
    private const val STEPS_MAX = 100
    private const val STEP_MAX = 4000
    private const val TIMER_MAX = 86_400

    private val LANGUAGE = Regex("^[a-z]{2}$")
    private val UNSAFE_FILE_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        prettyPrint = true
    }

    @Serializable
    private data class Manifest(
        val format: String = "",
        val version: Int = 0,
        @SerialName("exported_at") val exportedAt: String? = null,
        val recipes: List<ArchivedRecipe> = emptyList()
    )

    /** Contenu exportable d'une recette de la bibliothèque. */
    fun fromRecipe(recipe: Recipe): ArchivedRecipe = ArchivedRecipe(
        title = recipe.title,
        description = recipe.description,
        notes = recipe.notes,
        servings = recipe.servings,
        prepTimeMin = recipe.prepTimeMin,
        cookTimeMin = recipe.cookTimeMin,
        totalTimeMin = recipe.totalTimeMin,
        difficulty = recipe.difficulty?.name,
        cuisine = recipe.cuisine,
        language = recipe.language,
        tags = recipe.tags,
        dietFlags = recipe.dietFlags.map { it.name }.sorted(),
        sourceUrl = recipe.sourceUrl,
        sourceName = recipe.sourceName,
        ingredients = recipe.ingredients.sortedBy { it.position }.map {
            ArchivedIngredient(
                name = it.name,
                group = it.group,
                quantity = it.quantity,
                quantityMax = it.quantityMax,
                unit = it.unit?.name,
                customUnit = it.customUnit.takeIf { _ -> it.unit == null },
                note = it.note,
                originalText = it.originalText
            )
        },
        steps = recipe.steps.sortedBy { it.position }.map { ArchivedStep(it.text, it.timerSeconds) }
    )

    /** Écrit l'archive dans [out] (fermé à la fin). */
    fun write(recipes: List<SharedRecipe>, out: OutputStream, exportedAt: Instant) {
        val named = recipes.mapIndexed { index, shared ->
            shared.recipe.copy(photo = shared.photo?.let { "$PHOTOS${index + 1}.webp" })
        }
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            val manifest = Manifest(FORMAT, VERSION, exportedAt.toString(), named)
            zip.write(json.encodeToString(Manifest.serializer(), manifest).toByteArray())
            zip.closeEntry()
            recipes.forEachIndexed { index, shared ->
                val photo = shared.photo ?: return@forEachIndexed
                zip.putNextEntry(ZipEntry(requireNotNull(named[index].photo)))
                zip.write(photo)
                zip.closeEntry()
            }
        }
    }

    /**
     * Lit une archive. Les recettes sans titre sont ignorées, les champs hors bornes retirés ou
     * tronqués. Lève [RecipeArchiveException].
     */
    fun read(input: InputStream): List<SharedRecipe> {
        val photos = HashMap<String, ByteArray>()
        val parsed = parse(unzip(input, photos))
        // Plus de recettes que la limite : refusé plutôt que tronqué en silence (essai : 314 exportées,
        // 200 proposées à l'import).
        if (parsed.recipes.size > MAX_RECIPES) fail(ArchiveProblem.TOO_LARGE)
        val recipes = parsed.recipes.mapNotNull(::sanitize)
        if (recipes.isEmpty()) fail(ArchiveProblem.EMPTY)
        return recipes.map { SharedRecipe(it, it.photo?.let(photos::get)) }
    }

    /** Parcourt l'archive : renvoie `recipes.json` et range les photos dans [photos]. */
    private fun unzip(input: InputStream, photos: MutableMap<String, ByteArray>): ByteArray {
        var manifest: ByteArray? = null
        var total = 0L
        var entries = 0
        try {
            val zip = ZipInputStream(input)
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                if (entries > MAX_ENTRIES) fail(ArchiveProblem.TOO_LARGE)
                val bytes = when {
                    entry.isDirectory -> null
                    entry.name == MANIFEST -> zip.readAtMost(MAX_MANIFEST_BYTES).also { manifest = it }
                    entry.name.startsWith(PHOTOS) -> zip.readAtMost(MAX_PHOTO_BYTES).also { photos[entry.name] = it }
                    else -> null
                }
                total += bytes?.size ?: 0
                if (total > MAX_TOTAL_BYTES) fail(ArchiveProblem.TOO_LARGE)
            }
        } catch (_: ZipException) {
            fail(ArchiveProblem.NOT_RECIPES)
        }
        return manifest ?: fail(ArchiveProblem.NOT_RECIPES)
    }

    private fun parse(manifest: ByteArray): Manifest {
        val parsed = try {
            json.decodeFromString(Manifest.serializer(), manifest.decodeToString())
        } catch (_: IllegalArgumentException) {
            fail(ArchiveProblem.NOT_RECIPES)
        }
        if (parsed.format != FORMAT) fail(ArchiveProblem.NOT_RECIPES)
        if (parsed.version > VERSION) fail(ArchiveProblem.NEWER_VERSION)
        return parsed
    }

    /** Recette privée créée à partir d'une recette du fichier (nouveaux identifiants, `IMPORTED`). */
    fun toRecipe(
        recipe: ArchivedRecipe,
        recipeId: RecipeId,
        ownerId: UserId,
        now: Instant,
        newId: () -> UUID = UUID::randomUUID
    ): Recipe = Recipe(
        id = recipeId,
        ownerId = ownerId,
        visibility = Visibility.PRIVATE,
        origin = Origin.IMPORTED,
        forkedFromId = null,
        sourceUrl = recipe.sourceUrl,
        sourceName = recipe.sourceName,
        title = recipe.title,
        description = recipe.description,
        notes = recipe.notes,
        servings = recipe.servings,
        prepTimeMin = recipe.prepTimeMin,
        cookTimeMin = recipe.cookTimeMin,
        totalTimeMin = recipe.totalTimeMin,
        difficulty = recipe.difficulty?.let { d -> Difficulty.entries.firstOrNull { it.name == d } },
        cuisine = recipe.cuisine,
        imagePath = null,
        thumbPath = null,
        tags = recipe.tags,
        dietFlags = recipe.dietFlags.mapNotNull { f -> DietFlag.entries.firstOrNull { it.name == f } }.toSet(),
        language = recipe.language,
        ingredients = recipe.ingredients.mapIndexed { index, i ->
            Ingredient(
                id = newId(),
                position = index,
                group = i.group,
                quantity = i.quantity,
                quantityMax = i.quantityMax,
                unit = i.unit?.let { u -> UnitCode.entries.firstOrNull { it.name == u } },
                name = i.name,
                note = i.note,
                originalText = i.originalText,
                customUnit = i.customUnit
            )
        },
        steps = recipe.steps.mapIndexed { index, s -> Step(newId(), index, s.text, s.timerSeconds) },
        cookedCount = 0,
        createdAt = now,
        updatedAt = now
    )

    /**
     * Empreinte d'une recette (titre et ingrédients, sans accents, casse ni ordre) : une recette du
     * fichier de même empreinte qu'une recette de la bibliothèque y est « déjà ».
     */
    fun fingerprint(title: String, ingredientNames: List<String>): String =
        fold(title) + "|" + ingredientNames.map(::fold).sorted().joinToString(",")

    /** Nom du fichier exporté : le titre pour une recette, sinon « Recettes SmartRecipes (n) ». */
    fun fileName(titles: List<String>): String {
        val texts = com.smartrecipes.shared.i18n.ContentDefaults.current
        val base = if (titles.size == 1) titles.first() else texts.smartRecipesFile(titles.size)
        val safe = TextNormalization.collapseSpaces(base.replace(UNSAFE_FILE_CHARS, " ")).take(FILE_NAME_MAX).trim()
        return safe.ifEmpty { texts.recipes } + EXTENSION
    }

    private fun fold(text: String): String = TextNormalization.lowerNoAccents(TextNormalization.collapseSpaces(text))

    private fun fail(problem: ArchiveProblem): Nothing = throw RecipeArchiveException(problem)

    private fun ZipInputStream.readAtMost(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > limit) throw RecipeArchiveException(ArchiveProblem.TOO_LARGE)
        }
        return out.toByteArray()
    }

    private fun clean(text: String?, max: Int): String? = text?.trim()?.take(max)?.trim()?.takeIf { it.isNotEmpty() }

    private fun Int?.within(min: Int, max: Int): Int? = this?.takeIf { it in min..max }

    private fun sanitize(r: ArchivedRecipe): ArchivedRecipe? {
        val title = clean(r.title, TITLE_MAX) ?: return null
        return ArchivedRecipe(
            title = title,
            description = clean(r.description, DESCRIPTION_MAX),
            notes = clean(r.notes, NOTES_MAX),
            servings = r.servings.within(SERVINGS, SERVINGS_MAX),
            prepTimeMin = r.prepTimeMin.within(0, TIME_MAX),
            cookTimeMin = r.cookTimeMin.within(0, TIME_MAX),
            totalTimeMin = r.totalTimeMin.within(0, TIME_MAX),
            difficulty = r.difficulty?.takeIf { d -> Difficulty.entries.any { it.name == d } },
            cuisine = clean(r.cuisine, CUISINE_MAX),
            language = r.language?.trim()?.lowercase()?.takeIf { LANGUAGE.matches(it) },
            tags = r.tags.mapNotNull { clean(it, TAG_MAX) }.distinct().take(TAGS_MAX),
            dietFlags = r.dietFlags.filter { f -> DietFlag.entries.any { it.name == f } }.distinct(),
            sourceUrl = r.sourceUrl?.trim()?.takeIf {
                it.length <= SOURCE_URL_MAX && (it.startsWith("https://") || it.startsWith("http://"))
            },
            sourceName = clean(r.sourceName, SOURCE_NAME_MAX),
            photo = r.photo,
            ingredients = r.ingredients.asSequence().mapNotNull(::sanitize).take(INGREDIENTS_MAX).toList(),
            steps = r.steps.asSequence().mapNotNull { s ->
                clean(s.text, STEP_MAX)?.let { ArchivedStep(it, s.timerSeconds.within(1, TIMER_MAX)) }
            }.take(STEPS_MAX).toList()
        )
    }

    private fun sanitize(i: ArchivedIngredient): ArchivedIngredient? {
        val name = clean(i.name, NAME_MAX) ?: return null
        val quantity = i.quantity?.takeIf { it.isFinite() && it in 0.0..QUANTITY_MAX }
        val code = i.unit?.trim()?.takeIf { u -> UnitCode.entries.any { it.name == u } }
        return ArchivedIngredient(
            name = name,
            group = clean(i.group, GROUP_MAX),
            quantity = quantity,
            quantityMax = i.quantityMax?.takeIf { quantity != null && it.isFinite() && it in quantity..QUANTITY_MAX },
            unit = code,
            // Unité inconnue de cette version (catalogue plus récent) : gardée comme texte.
            customUnit = if (code == null) clean(i.customUnit ?: i.unit, UNIT_MAX) else null,
            note = clean(i.note, NOTE_MAX),
            originalText = clean(i.originalText, NOTE_MAX)
        )
    }
}
