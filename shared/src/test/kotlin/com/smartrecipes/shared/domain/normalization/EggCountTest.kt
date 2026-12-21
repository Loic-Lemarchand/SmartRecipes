package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.UnitCode
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Œufs pesés affichés avec leur nombre (signalé le 2026-12-19 : « œufs en grammes, incohérent »). */
class EggCountTest {

    init {
        QuantityFormatter.language = { "fr" }
    }

    private fun ingredient(quantity: Double?, unit: UnitCode?, name: String, note: String? = null) =
        Ingredient(UUID.randomUUID(), 0, null, quantity, null, unit, name, note, null)

    @Test
    fun `oeufs entiers peses donnent leur nombre`() {
        val eggs = ingredient(200.0, UnitCode.G, "œufs")
        assertEquals("4 (200 g)", IngredientText.quantity(eggs))
        assertEquals("4 œufs (200 g)", IngredientText.line(eggs))
        assertEquals("2 (100 g)", IngredientText.quantity(ingredient(100.0, UnitCode.G, "œufs entiers")))
        assertEquals("5 (250 g)", IngredientText.quantity(ingredient(250.0, UnitCode.G, "d’œufs entiers")))
    }

    @Test
    fun `jaunes et blancs ont leur propre poids`() {
        assertEquals("3 (60 g)", IngredientText.quantity(ingredient(60.0, UnitCode.G, "Jaunes d'œufs")))
        assertEquals("1 (35 g)", IngredientText.quantity(ingredient(35.0, UnitCode.G, "Blancs d'œufs")))
        assertEquals("5 (150 g)", IngredientText.quantity(ingredient(150.0, UnitCode.G, "blancs d’œufs")))
        assertEquals("2 (40 g)", IngredientText.quantity(ingredient(40.0, UnitCode.G, "egg yolks")))
    }

    @Test
    fun `mise a l echelle du nombre et du poids`() {
        val eggs = ingredient(200.0, UnitCode.G, "oeufs")
        // 4 œufs pour 6 → 3 personnes : 2 œufs, 100 g.
        assertEquals("2 (100 g)", IngredientText.quantity(eggs, recipeServings = 6, requestedServings = 3))
        assertEquals(
            "2 oeufs (100 g) battus",
            IngredientText.line(eggs.copy(note = "battus"), recipeServings = 6, requestedServings = 3)
        )
    }

    @Test
    fun `autres ingredients et oeufs comptes inchanges`() {
        assertEquals("3", IngredientText.quantity(ingredient(3.0, null, "œufs")))
        assertEquals("3 œufs", IngredientText.line(ingredient(3.0, null, "œufs")))
        assertEquals("200 g", IngredientText.quantity(ingredient(200.0, UnitCode.G, "farine")))
        assertEquals("50 g", IngredientText.quantity(ingredient(50.0, UnitCode.G, "œufs de lump")))
        assertEquals("100 g", IngredientText.quantity(ingredient(100.0, UnitCode.G, "blancs de poulet")))
        assertEquals("100 g", IngredientText.quantity(ingredient(100.0, UnitCode.G, "chocolat blanc")))
        assertEquals("20 cl", IngredientText.quantity(ingredient(20.0, UnitCode.CL, "œufs")))
    }

    @Test
    fun `poids d une piece`() {
        assertEquals(50.0, EggCount.gramsPerPiece("gros œufs"))
        assertEquals(10.0, EggCount.gramsPerPiece("œufs de caille"))
        assertNull(EggCount.gramsPerPiece("bœuf haché"))
        assertNull(EggCount.gramsPerPiece("œufs de Pâques en chocolat"))
    }
}
