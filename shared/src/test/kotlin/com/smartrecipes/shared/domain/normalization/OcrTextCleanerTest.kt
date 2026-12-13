package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OcrTextCleanerTest {

    @Test
    fun `retire le bruit d'une capture d'ecran WhatsApp`() {
        val text = """
            13:13 O
            Maman
            2 photos
            INGRÉDIENTS
            • 250 g de riz pour risotto
            HD
            Faites cuire environ 20 minutes à 12:30 près.
            12:37
            2026.11.07 21:06
        """.trimIndent()
        assertEquals(
            "Maman\nINGRÉDIENTS\n• 250 g de riz pour risotto\nFaites cuire environ 20 minutes à 12:30 près.",
            OcrTextCleaner.clean(text)
        )
    }

    @Test
    fun `garde les lignes de recette qui ressemblent a du bruit`() {
        val text = "4 PERSONNES\n15 MIN\n45 MIN\n1h30\n• 2 courgettes\n100 g de beurre\n1h30 de cuisson"
        assertEquals(text, OcrTextCleaner.clean(text))
    }
}
