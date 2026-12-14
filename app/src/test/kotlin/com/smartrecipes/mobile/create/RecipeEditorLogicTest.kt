package com.smartrecipes.mobile.create

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Listes éditables et passage lignes ↔ ingrédients / étapes (design §10.5). */
class RecipeEditorLogicTest {

    @Test
    fun `un collage de plusieurs lignes donne plusieurs lignes sans puces ni vides`() {
        val lines = LineListEditing.add(
            emptyList(),
            "- 250 g de farine\n\n• 3 œufs\n  * 1 pincée de sel  ",
            stripNumbering = false
        )
        assertEquals(listOf("250 g de farine", "3 œufs", "1 pincée de sel"), lines.map { it.text })
    }

    @Test
    fun `les numeros des etapes collees sont retires, pas ceux des ingredients`() {
        val pasted = "1. Mélanger.\n2) Cuire 20 min.\nÉtape 3 : Servir."
        assertEquals(
            listOf("Mélanger.", "Cuire 20 min.", "Servir."),
            LineListEditing.split(pasted, stripNumbering = true)
        )
        assertEquals(listOf("2 oeufs"), LineListEditing.split("2 oeufs", stripNumbering = true))
    }

    @Test
    fun `un retour a la ligne dans une ligne la coupe en deux`() {
        val start = listOf(EditorLine("a"), EditorLine("farine\nsucre"), EditorLine("z"))
        val first = start[1]
        val updated = LineListEditing.update(start, 1, "farine\nsucre", stripNumbering = false)
        assertEquals(listOf("a", "farine", "sucre", "z"), updated.map { it.text })
        assertEquals(first.key, updated[1].key, "la première partie garde l'identité de la ligne")
    }

    @Test
    fun `deplacer et supprimer`() {
        val lines = listOf("a", "b", "c").map { EditorLine(it) }
        assertEquals(listOf("b", "c", "a"), LineListEditing.move(lines, 0, 2).map { it.text })
        assertEquals(listOf("a", "c"), LineListEditing.remove(lines, 1).map { it.text })
        assertSame(lines, LineListEditing.move(lines, 0, 9))
    }

    @Test
    fun `les lignes sont analysees, les sections deviennent des groupes`() {
        val lines = listOf(
            "Pâte :",
            "250 g de farine",
            "3 oeufs",
            "Garniture:",
            "1 pincée de sel",
            "  "
        ).map { EditorLine(it) }
        val ingredients = RecipeDraftMapper.ingredients(lines, originals = emptyList())

        assertEquals(3, ingredients.size)
        assertEquals(listOf(0, 1, 2), ingredients.map { it.position })
        val farine = ingredients[0]
        assertEquals(250.0, farine.quantity!!, 1e-9)
        assertEquals(UnitCode.G, farine.unit)
        assertEquals("farine", farine.name)
        assertEquals("250 g de farine", farine.originalText)
        assertEquals("Pâte", farine.group)
        assertEquals(3.0, ingredients[1].quantity!!, 1e-9)
        assertEquals("Garniture", ingredients[2].group)
        assertEquals(UnitCode.PINCH, ingredients[2].unit)
    }

    @Test
    fun `une ligne inchangee garde l'ingredient d'origine, une ligne modifiee garde son id`() {
        val farine = Ingredient(
            id = UUID.randomUUID(), position = 0, group = null, quantity = 250.0, quantityMax = null,
            unit = UnitCode.G, name = "farine", note = null, originalText = "250 g de farine",
            normalizedName = "farine"
        )
        val sucre = farine.copy(id = UUID.randomUUID(), position = 1, name = "sucre", originalText = "50 g de sucre")
        val lines = RecipeDraftMapper.ingredientLines(listOf(farine, sucre))
        val edited = LineListEditing.move(LineListEditing.update(lines, 1, "80 g de sucre", false), 1, 0)

        val result = RecipeDraftMapper.ingredients(edited, listOf(farine, sucre))
        assertEquals(sucre.id, result[0].id)
        assertEquals(80.0, result[0].quantity!!, 1e-9)
        assertEquals(farine.copy(position = 1), result[1])
    }

    @Test
    fun `une ancienne ligne non analysee est analysee au prochain enregistrement`() {
        val legacy = Ingredient(
            id = UUID.randomUUID(), position = 0, group = null, quantity = null, quantityMax = null,
            unit = null, name = "250 g de farine", note = null, originalText = "250 g de farine"
        )
        val result = RecipeDraftMapper.ingredients(RecipeDraftMapper.ingredientLines(listOf(legacy)), listOf(legacy))
        assertEquals(legacy.id, result.single().id)
        assertEquals(250.0, result.single().quantity!!, 1e-9)
        assertEquals("farine", result.single().name)
    }

    @Test
    fun `les sections existantes reapparaissent a la modification`() {
        val base = Ingredient(
            id = UUID.randomUUID(), position = 0, group = "Pâte", quantity = null, quantityMax = null,
            unit = null, name = "farine", note = null, originalText = "farine"
        )
        val lines = RecipeDraftMapper.ingredientLines(
            listOf(base, base.copy(id = UUID.randomUUID(), position = 1, name = "sel", originalText = "sel"))
        )
        assertEquals(listOf("Pâte:", "farine", "sel"), lines.map { it.text })
        assertTrue(lines[0].isHeader)
    }

    @Test
    fun `etapes avec minuteur detecte et ordre conserve`() {
        val existing = Step(UUID.randomUUID(), 0, "Mélanger.", null)
        val lines = RecipeDraftMapper.stepLines(listOf(existing)) + EditorLine("Cuire 20 min.")
        val steps = RecipeDraftMapper.steps(lines, listOf(existing))
        assertSame(existing.text, steps[0].text)
        assertNull(steps[0].timerSeconds)
        assertEquals(20 * 60, steps[1].timerSeconds)
        assertEquals(listOf(0, 1), steps.map { it.position })
    }
}
