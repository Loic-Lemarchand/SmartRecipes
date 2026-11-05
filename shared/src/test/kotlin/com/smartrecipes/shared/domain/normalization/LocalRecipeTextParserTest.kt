package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Analyse locale de repli, sans IA (formats d'export et de blog courants). */
class LocalRecipeTextParserTest {

    @Test
    fun `export a rubriques anglaises avec nutrition et notes`() {
        val text = """
            Sauce Katsudon

            Description:
            Une sauce sucrée-salée pour le katsudon.

            Servings: 2
            Prep Time: 10 minutes
            Cook Time: 1 h 15
            Source: https://example.com/katsudon

            Ingredients:
            - 2 tori katsu cuits
            - 1 oignon
            Sauce:
            - 10 cl de dashi
            - 2 c. à soupe de sauce soja

            Instructions:
            1. Émincer l'oignon et le faire revenir
            dans un peu d'huile.
            2. Ajouter la sauce et cuire 5 minutes.

            Nutrition:
            Serving Size: 1 portion
            Calories: estimé

            Notes:
            Se conserve 1 semaine au frigo.
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals("Sauce Katsudon", r.title)
        assertEquals(2, r.servings)
        assertEquals(10, r.prepTimeMin)
        assertEquals(75, r.cookTimeMin)
        assertEquals("https://example.com/katsudon", r.sourceUrl)
        assertEquals(
            listOf(
                "2 tori katsu cuits",
                "1 oignon",
                "10 cl de dashi",
                "2 c. à soupe de sauce soja"
            ),
            r.ingredients.map {
                it.name
            }
        )
        assertEquals(listOf(null, null, "Sauce", "Sauce"), r.ingredients.map { it.group })
        assertEquals(
            listOf("Émincer l'oignon et le faire revenir dans un peu d'huile.", "Ajouter la sauce et cuire 5 minutes."),
            r.steps.map { it.text }
        )
        assertTrue(r.description!!.contains("sucrée-salée"))
        assertTrue(r.description!!.contains("Note : Se conserve"))
        assertTrue("Calories" !in r.description!!, "la rubrique nutrition est ignorée")
        assertTrue(r.confidence < 0.6, "confiance basse : bandeau « vérifiez »")
    }

    @Test
    fun `blog francais avec personnes dans la rubrique et sections`() {
        val text = """
            Tarte aux pommes

            Ingrédients pour 6 personnes :
            Pour la pâte :
            • 250 g de farine
            • 125 g de beurre
            Pour la garniture :
            • 4 pommes

            Préparation :
            Étape 1 : Préparer la pâte.
            Étape 2 : Cuire 35 min à 180 °C.
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals(6, r.servings)
        assertEquals(listOf("Pour la pâte", "Pour la pâte", "Pour la garniture"), r.ingredients.map { it.group })
        assertEquals(listOf("Préparer la pâte.", "Cuire 35 min à 180 °C."), r.steps.map { it.text })
    }

    @Test
    fun `sans rubrique, quantites en ingredients et phrases en etapes`() {
        val text = """
            Pâtes au pesto pour 2 personnes
            200 g de spaghetti, 3 cuillères à soupe de pesto, 30 g de parmesan.
            Cuire les pâtes 9 minutes. Égoutter, ajouter le pesto et le parmesan.
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals("Pâtes au pesto pour 2 personnes", r.title)
        assertEquals(
            listOf(
                "200 g de spaghetti",
                "3 cuillères à soupe de pesto",
                "30 g de parmesan"
            ),
            r.ingredients.map {
                it.name
            }
        )
        assertEquals(1, r.steps.size)
    }

    @Test
    fun `description sur une ligne sans son intitule`() {
        val text = """
            Sauce curry
            Description: Une sauce douce, idéale avec du riz et un tonkatsu, prête en quarante minutes environ.
            Ingredients:
            40 g de beurre
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals(
            "Une sauce douce, idéale avec du riz et un tonkatsu, prête en quarante minutes environ.",
            r.description
        )
    }

    @Test
    fun `un texte sans recette ne donne rien`() {
        assertNull(LocalRecipeTextParser.parse("Bonjour, à demain pour le dîner !"))
        assertNull(LocalRecipeTextParser.parse(""))
    }
}
