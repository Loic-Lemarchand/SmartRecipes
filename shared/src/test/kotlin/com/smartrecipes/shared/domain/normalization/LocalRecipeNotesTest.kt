package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Notes séparées des étapes par l'analyse sans IA : mêmes cas que `web/shared/localParse_test.ts`. */
class LocalRecipeNotesTest {

    private val base = "Cake aux olives\nPour 6 personnes\nIngrédients\n- 200 g de farine\n- 3 œufs\n- 100 g d'olives\n"

    @Test
    fun `astuce entre deux etapes n est pas une etape`() {
        val r = LocalRecipeTextParser.parse(
            base + "Préparation\n1. Mélanger la farine et les œufs.\nAstuce : tamisez la farine\n" +
                "pour éviter les grumeaux.\n2. Ajouter les olives.\n3. Conseil du chef : servez-le tiède.\n" +
                "4. Cuire 40 minutes."
        )!!
        assertEquals(
            listOf("Mélanger la farine et les œufs.", "Ajouter les olives.", "Cuire 40 minutes."),
            r.steps.map { it.text }
        )
        assertEquals("Tamisez la farine pour éviter les grumeaux.\nServez-le tiède.", r.notes)
        assertNull(r.description)
    }

    @Test
    fun `rubriques, intitule parlant garde, personnes et temps laisses dans la note`() {
        val r = LocalRecipeTextParser.parse(
            base + "Préparation\nMélanger.\nCuire 40 minutes.\n\nConseils du chef :\n" +
                "• Pour 8 personnes, doublez les quantités.\n• Cuisson : 5 min de plus dans un moule en verre.\n\n" +
                "Conservation\n3 jours au frais.\n\nSource : https://exemple.fr/cake"
        )!!
        assertEquals(2, r.steps.size)
        assertEquals(
            "Pour 8 personnes, doublez les quantités.\nCuisson : 5 min de plus dans un moule en verre.\n" +
                "Conservation : 3 jours au frais.",
            r.notes
        )
        assertEquals(6, r.servings)
        assertNull(r.cookTimeMin)
        assertEquals("https://exemple.fr/cake", r.sourceUrl)
    }

    @Test
    fun `encadre sans deux-points entre les etapes numerotees`() {
        val r = LocalRecipeTextParser.parse(
            base + "Préparation\n1. Mélanger.\n2. Verser dans un moule.\nL’astuce du chef\nBeurrez bien le moule.\n" +
                "3. Cuire 40 minutes."
        )!!
        assertEquals(listOf("Mélanger.", "Verser dans un moule.", "Cuire 40 minutes."), r.steps.map { it.text })
        assertEquals("Beurrez bien le moule.", r.notes)
    }

    @Test
    fun `la note des internautes n en est pas une`() {
        val rated = base.replaceFirst("\n", "\nNote : 4,5/5\n")
        val r = LocalRecipeTextParser.parse(rated + "Préparation\nMélanger.\nCuire 40 minutes.")!!
        assertNull(r.notes)
        assertNull(r.description)
    }
}
