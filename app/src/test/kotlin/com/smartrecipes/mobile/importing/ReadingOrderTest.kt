package com.smartrecipes.mobile.importing

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ordre de lecture d'une page de livre de cuisine lue sur le téléphone (ML Kit). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ReadingOrderTest {

    private fun block(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrBlock(Rect(left, top, right, bottom), text)

    @Test
    fun `page en deux colonnes - titre, ingredients a gauche puis etapes a droite`() {
        // Ordre de détection mélangé, comme ML Kit le renvoie parfois.
        val blocks = listOf(
            block("1. Mélanger la farine et les œufs.", 520, 200, 1000, 260),
            block("250 g de farine", 0, 200, 400, 240),
            block("Crêpes de la Chandeleur", 0, 0, 1000, 80),
            block("2. Ajouter le lait.", 520, 280, 1000, 340),
            block("4 œufs", 0, 250, 400, 290),
            block("Bon appétit !", 0, 900, 1000, 960)
        )
        assertEquals(
            listOf(
                "Crêpes de la Chandeleur",
                "250 g de farine",
                "4 œufs",
                "1. Mélanger la farine et les œufs.",
                "2. Ajouter le lait.",
                "Bon appétit !"
            ),
            ReadingOrder.order(blocks).map { it.text }
        )
    }

    @Test
    fun `une seule colonne - de haut en bas`() {
        val blocks = listOf(
            block("Étape 2", 10, 300, 600, 340),
            block("Étape 1", 12, 200, 590, 240),
            block("Titre", 0, 0, 300, 50)
        )
        assertEquals(listOf("Titre", "Étape 1", "Étape 2"), ReadingOrder.order(blocks).map { it.text })
    }

    @Test
    fun `blocs sans position gardes a la fin et blocs vides ignores`() {
        val blocks = listOf(
            OcrBlock(null, "note"),
            block("  ", 0, 0, 10, 10),
            block("A", 0, 0, 100, 20),
            block("B", 0, 30, 100, 50)
        )
        assertEquals(listOf("A", "B", "note"), ReadingOrder.order(blocks).map { it.text })
    }
}
