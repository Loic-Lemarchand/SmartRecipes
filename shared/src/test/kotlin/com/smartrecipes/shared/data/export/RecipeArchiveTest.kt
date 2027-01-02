package com.smartrecipes.shared.data.export

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RecipeArchiveTest {

    private val owner = UUID.randomUUID()

    private fun recipe(title: String = "Crêpes de Mamie") = Recipe(
        id = UUID.randomUUID(), ownerId = owner, visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = "https://exemple.fr/crepes", sourceName = "Exemple",
        title = title, description = "Les meilleures", servings = 4, prepTimeMin = 10, cookTimeMin = 20,
        totalTimeMin = 30, difficulty = Difficulty.EASY, cuisine = "Française", imagePath = "u/r/a.webp",
        thumbPath = "u/r/a_thumb.webp", tags = listOf("dessert", "goûter"), dietFlags = setOf(DietFlag.VEGETARIAN),
        language = "fr",
        ingredients = listOf(
            Ingredient(UUID.randomUUID(), 1, null, 50.0, null, UnitCode.CL, "lait", null, "50 cl de lait"),
            Ingredient(UUID.randomUUID(), 0, "Pâte", 250.0, 300.0, UnitCode.G, "farine", "tamisée", null),
            Ingredient(UUID.randomUUID(), 2, null, 1.0, null, null, "beurre", null, null, customUnit = "noix")
        ),
        steps = listOf(
            Step(UUID.randomUUID(), 1, "Cuire 2 minutes.", 120),
            Step(UUID.randomUUID(), 0, "Mélanger.", null)
        ),
        cookedCount = 7, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
        notes = "Servir tiède.\nVariante : au sarrasin"
    )

    private fun archive(vararg recipes: SharedRecipe): ByteArray =
        ByteArrayOutputStream().also { RecipeArchive.write(recipes.toList(), it, Instant.EPOCH) }.toByteArray()

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun read(bytes: ByteArray) = RecipeArchive.read(ByteArrayInputStream(bytes))

    private fun problem(bytes: ByteArray) = assertThrows<RecipeArchiveException> { read(bytes) }.problem

    @Test
    fun `aller-retour - contenu, ordre et photos conserves`() {
        val photo = byteArrayOf(1, 2, 3, 4)
        val bytes = archive(
            SharedRecipe(RecipeArchive.fromRecipe(recipe()), photo),
            SharedRecipe(RecipeArchive.fromRecipe(recipe("Tarte")), null)
        )
        val back = read(bytes)
        assertEquals(listOf("Crêpes de Mamie", "Tarte"), back.map { it.recipe.title })
        assertEquals("Servir tiède.\nVariante : au sarrasin", back[0].recipe.notes)
        assertArrayEquals(photo, back[0].photo)
        assertNull(back[1].photo)
        val crepes = back[0].recipe
        assertEquals(listOf("farine", "lait", "beurre"), crepes.ingredients.map { it.name })
        assertEquals("G", crepes.ingredients[0].unit)
        assertEquals(300.0, crepes.ingredients[0].quantityMax)
        assertEquals("noix", crepes.ingredients[2].customUnit)
        assertEquals(listOf("Mélanger.", "Cuire 2 minutes."), crepes.steps.map { it.text })
        assertEquals(120, crepes.steps[1].timerSeconds)
        assertEquals(listOf("VEGETARIAN"), crepes.dietFlags)
    }

    @Test
    fun `la recette importee est privee, IMPORTED, avec de nouveaux identifiants`() {
        val original = recipe()
        val shared = read(archive(SharedRecipe(RecipeArchive.fromRecipe(original), null))).single()
        val id = UUID.randomUUID()
        val me = UUID.randomUUID()
        val now = Instant.parse("2026-11-05T10:00:00Z")
        val imported = RecipeArchive.toRecipe(shared.recipe, id, me, now)
        assertEquals(id, imported.id)
        assertEquals(me, imported.ownerId)
        assertEquals(Origin.IMPORTED, imported.origin)
        assertEquals(Visibility.PRIVATE, imported.visibility)
        assertEquals(0, imported.cookedCount)
        assertNull(imported.imagePath)
        assertEquals(now, imported.updatedAt)
        assertEquals(Difficulty.EASY, imported.difficulty)
        assertEquals(UnitCode.G, imported.ingredients[0].unit)
        assertEquals(listOf(0, 1, 2), imported.ingredients.map { it.position })
        assertTrue(imported.ingredients.none { i -> original.ingredients.any { it.id == i.id } })
        assertEquals("Exemple", imported.sourceName)
    }

    @Test
    fun `un fichier qui n'est pas une archive de recettes est refuse`() {
        assertEquals(ArchiveProblem.NOT_RECIPES, problem("pas un zip".toByteArray()))
        assertEquals(ArchiveProblem.NOT_RECIPES, problem(zip("autre.txt" to "x")))
        assertEquals(ArchiveProblem.NOT_RECIPES, problem(zip("recipes.json" to "{pas du json")))
        assertEquals(
            ArchiveProblem.NOT_RECIPES,
            problem(zip("recipes.json" to """{"format":"autre","version":1,"recipes":[{"title":"A"}]}"""))
        )
    }

    @Test
    fun `version plus recente et fichier vide`() {
        assertEquals(
            ArchiveProblem.NEWER_VERSION,
            problem(zip("recipes.json" to """{"format":"smartrecipes/recipes","version":2,"recipes":[]}"""))
        )
        val blank = """{"format":"smartrecipes/recipes","version":1,"recipes":[{"title":"  "}]}"""
        assertEquals(ArchiveProblem.EMPTY, problem(zip("recipes.json" to blank)))
    }

    @Test
    fun `gros fichier - tout est lu, au-dela de la limite refuse plutot que tronque`() {
        // Essai sur émulateur : 314 recettes exportées, seulement 200 proposées à l'import.
        val many = (1..314).map { SharedRecipe(RecipeArchive.fromRecipe(recipe("Recette $it")), null) }
        assertEquals(314, read(archive(*many.toTypedArray())).size)
        val tooMany = (1..RecipeArchive.MAX_RECIPES + 1).map { SharedRecipe(ArchivedRecipe(title = "R$it"), null) }
        assertEquals(ArchiveProblem.TOO_LARGE, problem(archive(*tooMany.toTypedArray())))
    }

    @Test
    fun `photo trop lourde - fichier refuse`() {
        val big = String(CharArray(5 * 1024 * 1024) { 'a' })
        val manifest = """{"format":"smartrecipes/recipes","version":1,""" +
            """"recipes":[{"title":"A","photo":"photos/1.webp"}]}"""
        val bytes = zip("recipes.json" to manifest, "photos/1.webp" to big)
        assertEquals(ArchiveProblem.TOO_LARGE, problem(bytes))
    }

    @Test
    fun `les champs hors bornes sont retires ou tronques`() {
        val manifest = """
            {"format":"smartrecipes/recipes","version":1,"futur":true,"recipes":[{
              "title":"  ${"T".repeat(250)}  ","servings":0,"total_time_min":99999,"difficulty":"EXTREME",
              "language":"Français","cuisine":"${"c".repeat(80)}","diet_flags":["VEGAN","CARNIVORE"],
              "source_url":"javascript:alert(1)","tags":["a","a"," ","${"t".repeat(50)}"],
              "ingredients":[{"name":" "},{"name":"sel","quantity":-1,"quantity_max":3,"unit":"DASH"},
                             {"name":"sucre","quantity":2,"quantity_max":1,"unit":"G"}],
              "steps":[{"text":""},{"text":"Servir.","timer_seconds":0}]
            }]}
        """.trimIndent()
        val r = read(zip("recipes.json" to manifest)).single().recipe
        assertEquals(200, r.title.length)
        assertNull(r.servings)
        assertNull(r.totalTimeMin)
        assertNull(r.difficulty)
        assertNull(r.language)
        assertEquals(60, r.cuisine?.length)
        assertEquals(listOf("VEGAN"), r.dietFlags)
        assertNull(r.sourceUrl)
        assertEquals(listOf("a", "t".repeat(40)), r.tags)
        assertEquals(listOf("sel", "sucre"), r.ingredients.map { it.name })
        assertNull(r.ingredients[0].quantity)
        assertNull(r.ingredients[0].quantityMax)
        assertNull(r.ingredients[0].unit)
        assertEquals("DASH", r.ingredients[0].customUnit)
        assertNull(r.ingredients[1].quantityMax)
        assertEquals(listOf("Servir."), r.steps.map { it.text })
        assertNull(r.steps[0].timerSeconds)
    }

    @Test
    fun `empreinte - sans accents, casse ni ordre des ingredients`() {
        assertEquals(
            RecipeArchive.fingerprint("Crêpes  de Mamie", listOf("Farine", "lait")),
            RecipeArchive.fingerprint("crepes de mamie", listOf("lait", "farine"))
        )
        assertNotEquals(
            RecipeArchive.fingerprint("Crêpes", listOf("farine")),
            RecipeArchive.fingerprint("Crêpes", listOf("farine", "sucre"))
        )
    }

    @Test
    fun `nom du fichier`() {
        assertEquals("Crêpes - Mamie.smartrecipes", RecipeArchive.fileName(listOf("Crêpes - Mamie?")))
        assertEquals("Tarte a b.smartrecipes", RecipeArchive.fileName(listOf("Tarte a/b")))
        assertEquals("Recettes Faitout (3).smartrecipes", RecipeArchive.fileName(listOf("a", "b", "c")))
        assertEquals("Recettes.smartrecipes", RecipeArchive.fileName(listOf("///")))
    }
}
