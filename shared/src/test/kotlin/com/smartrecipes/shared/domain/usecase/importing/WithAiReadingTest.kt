package com.smartrecipes.shared.domain.usecase.importing

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** « Améliorer avec l'IA » (2026-11-09) : ce que la relecture remplace et ce qu'elle garde. */
class WithAiReadingTest {

    private fun recipe(
        title: String,
        ingredients: List<String>,
        steps: List<String>,
        servings: Int? = null,
        tags: List<String> = emptyList()
    ) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
        origin = Origin.IMPORTED, forkedFromId = null, sourceUrl = null, sourceName = null, title = title,
        description = null, servings = servings, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null,
        difficulty = null, cuisine = null, imagePath = null, thumbPath = null, tags = tags,
        dietFlags = emptySet(), language = null,
        ingredients = ingredients.mapIndexed { i, name ->
            Ingredient(UUID.randomUUID(), i, null, null, null, null, name, null, name)
        },
        steps = steps.mapIndexed { i, text -> Step(UUID.randomUUID(), i, text, null) },
        cookedCount = 2, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `titre, ingredients et etapes de l'IA, photo et historique gardes, etiquettes ajoutees`() {
        val local = recipe(
            "Mon gâteau",
            listOf("farine 200"),
            listOf("Tout mélanger et cuire."),
            tags = listOf("dessert")
        )
            .copy(imagePath = "photo.webp", visibility = Visibility.PUBLIC, difficulty = Difficulty.EASY)
        val ai = recipe(
            "Gâteau au yaourt",
            listOf("200 g de farine", "1 yaourt"),
            listOf("Mélanger.", "Cuire 35 min."),
            servings = 6,
            tags = listOf("gâteau", "Dessert")
        ).copy(language = "fr", difficulty = Difficulty.MEDIUM, dietFlags = setOf(DietFlag.VEGETARIAN))

        val improved = local.withAiReading(ai)

        assertEquals(local.id, improved.id)
        assertEquals("Gâteau au yaourt", improved.title)
        assertEquals("photo.webp", improved.imagePath)
        assertEquals(Visibility.PUBLIC, improved.visibility)
        assertEquals(2, improved.cookedCount)
        assertEquals(ai.ingredients, improved.ingredients)
        assertEquals(ai.steps, improved.steps)
        assertEquals(6, improved.servings)
        assertEquals("fr", improved.language)
        assertEquals(Difficulty.EASY, improved.difficulty, "déjà renseignée : gardée")
        assertEquals(listOf("dessert", "gâteau"), improved.tags)
        assertEquals(setOf(DietFlag.VEGETARIAN), improved.dietFlags)
    }

    @Test
    fun `ce que l'IA ne donne pas est garde`() {
        val local = recipe("Soupe", listOf("1 poireau"), listOf("Cuire."), servings = 4)
            .copy(description = "Celle de mamie", notes = "Se congèle.", prepTimeMin = 10)
        val ai = recipe("Soupe", listOf("1 poireau", "1 l d'eau"), listOf("Cuire 20 min."))

        val improved = local.withAiReading(ai)

        assertEquals(4, improved.servings)
        assertEquals("Celle de mamie", improved.description)
        assertEquals("Se congèle.", improved.notes)
        assertEquals(10, improved.prepTimeMin)
    }

    @Test
    fun `titre vide de l'IA, titre du telephone garde`() {
        val local = recipe("Soupe de poireaux", listOf("1 poireau"), listOf("Cuire."))
        val ai = recipe("  ", listOf("1 poireau"), listOf("Cuire 20 min."))

        assertEquals("Soupe de poireaux", local.withAiReading(ai).title)
    }
}
