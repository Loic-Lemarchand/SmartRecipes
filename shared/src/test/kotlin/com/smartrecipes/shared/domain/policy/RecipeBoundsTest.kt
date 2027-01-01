package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecipeBoundsTest {

    init {
        // Textes enregistrés attendus en français.
        com.smartrecipes.shared.i18n.ContentDefaults.language = { "fr" }
    }

    private fun recipe(
        title: String = "Gratin",
        ingredients: List<Ingredient> = emptyList(),
        steps: List<Step> = emptyList()
    ) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = ingredients, steps = steps, cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private fun ingredient(name: String, quantity: Double?, max: Double? = null) =
        Ingredient(UUID.randomUUID(), 0, null, quantity, max, UnitCode.G, name, null, null)

    @Test
    fun `recette valide inchangee`() {
        val valid = recipe(
            ingredients = listOf(ingredient("farine", 250.0)),
            steps = listOf(Step(UUID.randomUUID(), 0, "Mélanger.", 60))
        )
        assertEquals(valid, RecipeBounds.clamp(valid))
    }

    @Test
    fun `titre trop long coupe a 200 - la synchronisation ne peut plus etre refusee`() {
        // Essai sur émulateur : titre de 250 caractères, recette jamais envoyée au serveur.
        val clamped = RecipeBounds.clamp(recipe(title = "Titre".repeat(50)))
        assertEquals(200, clamped.title.length)
        assertEquals("Sans titre", RecipeBounds.clamp(recipe(title = "   ")).title)
        assertEquals(4000, RecipeBounds.clamp(recipe().copy(notes = "n".repeat(4100))).notes?.length)
    }

    @Test
    fun `valeurs impossibles retirees, lignes vides supprimees`() {
        val clamped = RecipeBounds.clamp(
            recipe(
                ingredients = listOf(
                    ingredient("sel", 100_000_000.0),
                    ingredient("sucre", 5.0, 2.0),
                    ingredient("  ", 1.0)
                ),
                steps = listOf(Step(UUID.randomUUID(), 0, "  ", null), Step(UUID.randomUUID(), 1, "Cuire.", 0))
            ).copy(servings = 0, totalTimeMin = 99_999, language = "Français", sourceUrl = "javascript:alert(1)")
        )
        assertEquals(listOf("sel", "sucre"), clamped.ingredients.map { it.name })
        assertNull(clamped.ingredients[0].quantity)
        assertNull(clamped.ingredients[1].quantityMax)
        assertEquals(listOf("Cuire."), clamped.steps.map { it.text })
        assertNull(clamped.steps[0].timerSeconds)
        assertNull(clamped.servings)
        assertNull(clamped.totalTimeMin)
        assertNull(clamped.language)
        assertNull(clamped.sourceUrl)
        assertTrue(RecipeValidator.validate(clamped).isEmpty())
    }
}
