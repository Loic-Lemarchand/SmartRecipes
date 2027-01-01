package com.smartrecipes.mobile.files

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Partage en texte d'une recette et de la liste de courses (N12). */
class PlainTextShareTest {

    private val labels = PlainTextShare.RecipeLabels(
        servings = { "Pour $it personnes" },
        ingredients = "Ingrédients",
        steps = "Étapes",
        notes = "Notes de la recette",
        source = { "Source : $it" }
    )

    @Test
    fun `recette complete - portions, groupes, etapes numerotees, source`() {
        val text = PlainTextShare.recipe(recipe(), servings = null, labels = labels)
        val lines = text.lines()
        assertEquals("Crêpes", lines[0])
        assertEquals("Pour 2 personnes", lines[1])
        assertTrue("Pâte" in lines)
        assertTrue(lines.any { it.startsWith("- 125 g") && it.contains("farine") }, text)
        assertTrue("1. Mélanger." in lines)
        assertTrue("2. Cuire." in lines)
        assertEquals("Source : https://exemple.fr/crepes", lines.last())
    }

    @Test
    fun `notes de la recette apres les etapes, avant la source`() {
        val noted = recipe().copy(notes = " Laisser reposer la pâte.\nVariante : au sarrasin ")
        val text = PlainTextShare.recipe(noted, servings = null, labels = labels)
        val end = "2. Cuire.\n\nNotes de la recette\nLaisser reposer la pâte.\nVariante : au sarrasin\n\nSource : "
        assertTrue(text.contains(end), text)
    }

    @Test
    fun `quantites a l echelle des portions choisies`() {
        val text = PlainTextShare.recipe(recipe(), servings = 4, labels = labels)
        assertTrue(text.contains("Pour 4 personnes"))
        assertTrue(text.lines().any { it.startsWith("- 250 g") }, text)
    }

    @Test
    fun `liste de courses par rayon, rayons vides ignores`() {
        val text = PlainTextShare.shopping(
            "Courses",
            listOf("Fruits et légumes" to listOf(item("citrons", 2.0)), "Surgelés" to emptyList())
        )
        assertEquals(listOf("Courses", "", "Fruits et légumes", "- 2 citrons"), text?.lines())
        assertNull(PlainTextShare.shopping("Courses", emptyList()))
    }

    private fun recipe() = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = "https://exemple.fr/crepes", sourceName = "exemple.fr", title = "Crêpes",
        description = null, servings = 2, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null,
        difficulty = Difficulty.EASY, cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr",
        ingredients = listOf(
            Ingredient(UUID.randomUUID(), 0, "Pâte", 125.0, null, UnitCode.G, "farine", null, null),
            Ingredient(UUID.randomUUID(), 1, "Pâte", 2.0, null, null, "œufs", null, null)
        ),
        steps = listOf(Step(UUID.randomUUID(), 0, "Mélanger.", null), Step(UUID.randomUUID(), 1, "Cuire.", null)),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private fun item(name: String, quantity: Double?) = ShoppingItem(
        id = UUID.randomUUID(), listId = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name,
        normalizedName = name, quantity = quantity, unit = null, aisle = Aisle.PRODUCE, isChecked = false,
        isManual = true, inPantry = false, note = null, sourceRecipeIds = emptyList(),
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
