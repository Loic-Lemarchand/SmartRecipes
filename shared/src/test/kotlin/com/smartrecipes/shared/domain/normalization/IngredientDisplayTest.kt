package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.data.local.entity.IngredientEntity
import com.smartrecipes.shared.data.mapping.RecipeMappers
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Affichage des ingrédients : unités libres (« pots ») et quantités sans unité arrondies au ½. */
class IngredientDisplayTest {

    init {
        // Attentes en français (virgule décimale, « c. à s. », « de farine »).
        QuantityFormatter.language = { "fr" }
    }

    private fun ingredient(quantity: Double?, unit: UnitCode? = null, name: String = "farine", custom: String? = null) =
        Ingredient(UUID.randomUUID(), 0, null, quantity, null, unit, name, null, null, customUnit = custom)

    @Test
    fun `quantite sans unite mise a l echelle arrondie au demi`() {
        // 3 œufs pour 4 → 5 personnes = 3,75 → « 4 », jamais « 3,8 ».
        assertEquals("4", QuantityFormatter.format(3.0, null, UnitSystem.METRIC, 4, 5))
        assertEquals("1 ½", QuantityFormatter.format(1.5, null, UnitSystem.METRIC))
        assertEquals("½", QuantityFormatter.format(0.5, null, UnitSystem.METRIC))
        assertEquals("¼", QuantityFormatter.format(0.1, null, UnitSystem.METRIC), "jamais « 0 »")
        assertEquals("12", QuantityFormatter.format(12.0, null, UnitSystem.METRIC))
        assertEquals("150", QuantityFormatter.format(151.0, null, UnitSystem.METRIC))
    }

    @Test
    fun `unite libre accordee avec la quantite`() {
        assertEquals("3 pots", QuantityFormatter.format(3.0, null, UnitSystem.METRIC, customUnit = "pots"))
        assertEquals("1 pot", QuantityFormatter.format(1.0, null, UnitSystem.METRIC, customUnit = "pots"))
        assertEquals("½ pot", QuantityFormatter.format(0.5, null, UnitSystem.METRIC, customUnit = "pot"))
        assertEquals("2 pots", QuantityFormatter.format(1.0, null, UnitSystem.METRIC, 3, 6, customUnit = "pot"))
        assertEquals("2 morceaux", QuantityFormatter.format(2.0, null, UnitSystem.METRIC, customUnit = "morceau"))
        assertEquals("1 bocal", QuantityFormatter.format(1.0, null, UnitSystem.METRIC, customUnit = "bocaux"))
    }

    @Test
    fun `ligne d ingredient avec liaison`() {
        assertEquals("3 pots de farine", IngredientText.line(ingredient(3.0, custom = "pots")))
        assertEquals(
            "1 pot d'huile de tournesol",
            IngredientText.line(ingredient(1.0, name = "huile de tournesol", custom = "pot"))
        )
        assertEquals("200 g farine", IngredientText.line(ingredient(200.0, UnitCode.G)))
        assertEquals("sel", IngredientText.line(ingredient(null, name = "sel")))
    }

    @Test
    fun `texte saisi - unite libre reconnue seulement suivie de de`() {
        val pots = QuantityParser.parse("3 pots de farine")
        assertEquals(3.0, pots.quantity)
        assertEquals("pots", pots.customUnit)
        assertEquals("farine", pots.name)
        val handful = QuantityParser.parse("1 poignée d'amandes")
        assertEquals("poignée", handful.customUnit)
        assertEquals("amandes", handful.name)
        val leaves = QuantityParser.parse("3 feuilles")
        assertNull(leaves.customUnit, "« 3 feuilles » seul : c'est l'ingrédient")
        assertEquals("feuilles", leaves.name)
        assertNull(QuantityParser.parse("200 g de farine").customUnit)
    }

    @Test
    fun `ancienne ligne - unite libre rangee dans la note reparee a la lecture`() {
        val entity = IngredientEntity(
            id = UUID.randomUUID().toString(),
            recipeId = UUID.randomUUID().toString(),
            ownerId = UUID.randomUUID().toString(),
            position = 0, group = null, quantity = 3.0, quantityMax = null, unit = null, name = "farine",
            normalizedName = "farine", note = "pots", originalText = "farine", updatedAt = 0L, deletedAt = null
        )
        val repaired = RecipeMappers.ingredientFromEntity(entity)
        assertEquals("pots", repaired.customUnit)
        assertNull(repaired.note)
        val stored = entity.copy(unit = "verres", note = "bien frais")
        assertEquals("verres", RecipeMappers.ingredientFromEntity(stored).customUnit)
        assertEquals("bien frais", RecipeMappers.ingredientFromEntity(stored).note)
        assertEquals(UnitCode.G, RecipeMappers.ingredientFromEntity(entity.copy(unit = "G", note = "tamisée")).unit)
    }
}
