package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.Visibility
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** Tests des bornes de validation (design §3.4). */
class RecipeValidatorTest {

    @Test
    fun `titre vide invalide`() {
        assertFalse(RecipeValidator.isTitleValid("   "))
        val errors = RecipeValidator.validate(recipe(title = ""))
        assertTrue(errors.any { it.field == "title" })
    }

    @Test
    fun `titre valide`() {
        assertTrue(RecipeValidator.isTitleValid("Tarte"))
        assertTrue(RecipeValidator.validate(recipe(title = "Tarte")).isEmpty())
    }

    @Test
    fun `portions hors bornes`() {
        assertTrue(RecipeValidator.validate(recipe(servings = 0)).any { it.field == "servings" })
        assertTrue(RecipeValidator.validate(recipe(servings = 101)).any { it.field == "servings" })
    }

    @Test
    fun `note personnelle bornee`() {
        assertNull(RecipeValidator.validatePersonalRating(3))
        assertNull(RecipeValidator.validatePersonalRating(null))
        assertNotNull(RecipeValidator.validatePersonalRating(0))
        assertNotNull(RecipeValidator.validatePersonalRating(6))
    }

    @Test
    fun `ingredient avec quantite negative invalide`() {
        val recipe = recipe(title = "Ok").copy(
            ingredients = listOf(
                Ingredient(UUID.randomUUID(), 0, null, -1.0, null, null, "farine", null, null, "farine"),
            ),
        )
        assertTrue(RecipeValidator.validate(recipe).any { it.field == "ingredient.quantity" })
    }

    @Test
    fun `etape sans texte invalide`() {
        val recipe = recipe(title = "Ok").copy(
            steps = listOf(Step(UUID.randomUUID(), 0, "", null)),
        )
        assertTrue(RecipeValidator.validate(recipe).any { it.field == "step.text" })
    }

    private fun recipe(title: String = "Titre", servings: Int? = 4) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = title, description = null, servings = servings,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = emptyList(), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )
}
