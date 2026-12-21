package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.normalization.RecipeTextSplitter.Result
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Plusieurs recettes dans un texte, repérées sans IA. */
class RecipeTextSplitterTest {

    private fun recipe(title: String, ingredient: String = "farine") = """
        $title
        Pour 4 personnes
        Préparation : 20 min

        Ingrédients :
        - 200 g de $ingredient
        - 3 œufs

        Préparation
        1. Mélanger le tout avec soin.
        2. Cuire 20 minutes au four.

    """.trimIndent()

    @Test
    fun `deux recettes bien presentees - un choix par recette, passages exacts`() {
        val text = recipe("Tarte aux pommes") + "\n" + recipe("Clafoutis", "cerises")
        val choices = (RecipeTextSplitter.split(text) as Result.Several).choices
        assertEquals(listOf("Tarte aux pommes", "Clafoutis"), choices.map { it.title })
        val first = choices[0].passage(text)!!
        assertTrue(first.startsWith("Tarte aux pommes") && first.endsWith("au four."), first)
        assertFalse(first.contains("Clafoutis"))
        val second = LocalRecipeTextParser.parse(choices[1].passage(text)!!)!!
        assertEquals("Clafoutis", second.title)
        assertEquals(2, second.ingredients.size)
        assertEquals(4, second.servings)
    }

    @Test
    fun `une recette seule, ou un plat en plusieurs parties - pas de menu`() {
        assertEquals(Result.Single, RecipeTextSplitter.split(recipe("Tarte aux pommes")))
        val parts = recipe("Tarte au citron") + "\n" + recipe("Garniture", "sucre")
        assertEquals(Result.Single, RecipeTextSplitter.split(parts))
        assertEquals(Result.Single, RecipeTextSplitter.split(recipe("Tarte") + "\n" + recipe("Pour la meringue")))
    }

    @Test
    fun `titres incertains - l'IA tranche`() {
        val intro = "Mon carnet de famille\n\n" + recipe("Tarte aux pommes") + "\n" + recipe("Clafoutis")
        assertEquals(Result.Unsure, RecipeTextSplitter.split(intro))
        val untitled = recipe("Tarte aux pommes") + "\nIngrédients :\n- 2 œufs\n\nPréparation\n1. Battre les œufs.\n"
        assertEquals(Result.Unsure, RecipeTextSplitter.split(untitled))
    }

    @Test
    fun `message fait de liens - une recette par lien, nommee par le texte voisin`() {
        val text = """
            Tarte aux pommes : https://exemple.fr/tarte
            Le flan de mamie
            https://exemple.fr/flan.
            https://www.autre.fr/recettes/soupe-de-potiron.html
            https://exemple.fr/tarte?utm_source=x
        """.trimIndent()
        val choices = RecipeTextSplitter.links(text)!!
        assertEquals(
            listOf("Tarte aux pommes", "Le flan de mamie", "autre.fr · soupe de potiron"),
            choices.map { it.title }
        )
        assertEquals("https://exemple.fr/flan", choices[1].url)
    }

    @Test
    fun `un seul lien, ou une recette qui cite des liens - pas un menu de liens`() {
        assertNull(RecipeTextSplitter.links("Regarde : https://exemple.fr/tarte"))
        val long = recipe("Tarte") + "Vu sur https://a.fr/1 et https://b.fr/2\n" + "Un long commentaire. ".repeat(20)
        assertNull(RecipeTextSplitter.links(long))
    }
}
