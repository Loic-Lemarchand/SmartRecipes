package com.smartrecipes.mobile.files

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Livre de recettes imprimable : contenu de chaque recette, dans l'ordre. */
class CookbookTextTest {

    private val labels = CookbookLabels(
        ingredients = "Ingrédients",
        steps = "Préparation",
        notes = "Notes",
        servings = { "$it personnes" },
        minutes = { "$it min" }
    )

    @Test
    fun `titre, reperes, ingredients groupes et etapes numerotees`() {
        val recipe = recipe(
            ingredients = listOf(
                ingredient(0, "farine", 250.0, UnitCode.G, group = "Pâte"),
                ingredient(1, "œufs", 3.0, null, group = "Pâte"),
                ingredient(2, "sucre glace", null, null, group = "Décor", note = "facultatif")
            ),
            steps = listOf("Mélanger.", "Cuire 20 min.")
        ).copy(notes = "Servir tiède.\n\nSe congèle.")
        val blocks = CookbookText.blocks(recipe, labels)
        assertEquals(
            listOf(
                CookbookBlock.Title("Crêpes"),
                CookbookBlock.Meta("4 personnes · 30 min"),
                CookbookBlock.Heading("Ingrédients"),
                CookbookBlock.Heading("Pâte"),
                CookbookBlock.Line("• 250 g farine"),
                CookbookBlock.Line("• 3 œufs"),
                CookbookBlock.Heading("Décor"),
                CookbookBlock.Line("• sucre glace (facultatif)"),
                CookbookBlock.Heading("Préparation"),
                CookbookBlock.Step(1, "Mélanger."),
                CookbookBlock.Step(2, "Cuire 20 min."),
                CookbookBlock.Heading("Notes"),
                CookbookBlock.Line("Servir tiède."),
                CookbookBlock.Line("Se congèle.")
            ),
            blocks
        )
    }

    private fun ingredient(
        position: Int,
        name: String,
        quantity: Double?,
        unit: UnitCode?,
        group: String? = null,
        note: String? = null
    ) = Ingredient(UUID.randomUUID(), position, group, quantity, null, unit, name, note, null)

    private fun recipe(ingredients: List<Ingredient>, steps: List<String>) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = "Crêpes", description = null, servings = 4,
        prepTimeMin = 10, cookTimeMin = 20, totalTimeMin = null, difficulty = Difficulty.EASY, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = ingredients,
        steps = steps.mapIndexed { i, text -> Step(UUID.randomUUID(), i, text, null) },
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
