package com.smartrecipes.mobile.importing

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Texte lu sur le téléphone : assez net pour un import texte, sinon images envoyées à l'IA. */
class OcrQualityTest {

    @Test
    fun `page de recette nette`() {
        val page = """
            Crêpes de la Chandeleur
            Pour 4 personnes
            250 g de farine
            4 œufs
            50 cl de lait
            1 pincée de sel
            Mélanger la farine et les œufs, puis ajouter le lait petit à petit.
            Laisser reposer une heure avant de cuire dans une poêle chaude.
        """.trimIndent()
        assertTrue(OcrQuality.looksLikeRecipe(page))
    }

    @Test
    fun `texte trop court, d une ligne ou illisible`() {
        assertFalse(OcrQuality.looksLikeRecipe("Crêpes\n250 g farine"))
        assertFalse(OcrQuality.looksLikeRecipe("a".repeat(300)))
        assertFalse(OcrQuality.looksLikeRecipe((1..10).joinToString("\n") { "§§ 12 / 3 ## 45 ++ 67 %% 89 $it" }))
    }
}
