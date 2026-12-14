package com.smartrecipes.shared.data.export

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Import depuis d'autres applications : export Paprika et tableur CSV. */
class ForeignRecipesTest {

    private val paprikaJson = """
        {"name": "Crêpes", "servings": "4", "source_url": "https://example.org/crepes",
         "ingredients": "250 g farine\n3 œufs\n50 cl lait",
         "directions": "1. Mélanger la farine et les œufs.\n2. Ajouter le lait.\n\nCuire.",
         "notes": "Repos 1 h", "photo_data": null}
    """.trimIndent()

    private fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
    }.toByteArray()

    @Test
    fun `export Paprika - archive de recettes compressees`() {
        val archive = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("Crêpes.paprikarecipe"))
                zip.write(gzip(paprikaJson))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("autre.txt"))
                zip.write("ignoré".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val recipe = ForeignRecipes.read(archive).single()
        assertEquals("Crêpes", recipe.title)
        assertEquals(listOf("250 g farine", "3 œufs", "50 cl lait"), recipe.ingredients)
        assertEquals(listOf("Mélanger la farine et les œufs.", "Ajouter le lait.", "Cuire."), recipe.steps)
        assertEquals("https://example.org/crepes", recipe.source)
    }

    @Test
    fun `recette Paprika seule et texte pour l import`() {
        val recipe = ForeignRecipes.read(gzip(paprikaJson)).single()
        val text = recipe.toText()
        assertTrue(text.startsWith("Crêpes\nPour 4\nSource : https://example.org/crepes"))
        assertTrue("Ingrédients\n- 250 g farine" in text)
        assertTrue("Préparation\n1. Mélanger la farine et les œufs.\n2. Ajouter le lait.\n3. Cuire." in text)
        assertTrue(text.endsWith("Note : Repos 1 h"))
    }

    @Test
    fun `tableur CSV - colonnes par leur nom, point-virgule, cellules sur plusieurs lignes`() {
        val csv = "﻿Nom;Ingrédients;Préparation;Portions\n" +
            "Soupe;\"2 poireaux\n1 l d'eau\";\"Couper; cuire 20 min.\";4\n" +
            ";sans titre;ignorée;2\n" +
            "\"Salade \"\"maison\"\"\";laitue|tomates;Mélanger.;2\n"
        val recipes = ForeignRecipes.read(csv.toByteArray())
        assertEquals(listOf("Soupe", "Salade \"maison\""), recipes.map { it.title })
        assertEquals(listOf("2 poireaux", "1 l d'eau"), recipes[0].ingredients)
        assertEquals(listOf("Couper; cuire 20 min."), recipes[0].steps)
        assertEquals(listOf("laitue", "tomates"), recipes[1].ingredients)
        assertEquals("4", recipes[0].servings)
    }

    @Test
    fun `format inconnu, rien`() {
        assertTrue(ForeignRecipes.read("bonjour\nau revoir".toByteArray()).isEmpty())
        assertTrue(ForeignRecipes.read(byteArrayOf(1, 2, 3)).isEmpty())
    }
}
