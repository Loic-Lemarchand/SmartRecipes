package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Remplacement d'un ingrédient proposé par l'assistant, dans la recette ou une copie. */
class RecipeSubstitutionTest {

    private val now = Instant.parse("2026-12-19T21:00:00Z")

    private fun ingredient(position: Int, name: String) = Ingredient(
        id = UUID.randomUUID(), position = position, group = null, quantity = null, quantityMax = null,
        unit = null, name = name, note = null, originalText = name
    )

    // Positions dans le désordre : l'index suit l'ordre d'affichage (position).
    private val recipe = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
        origin = Origin.IMPORTED, forkedFromId = null, sourceUrl = null, sourceName = null,
        title = "Gâteau", description = null, servings = 6, prepTimeMin = null, cookTimeMin = null,
        totalTimeMin = null, difficulty = null, cuisine = null, imagePath = "a/photo.webp", thumbPath = null,
        tags = emptyList(), dietFlags = emptySet(), language = null,
        ingredients = listOf(ingredient(1, "beurre"), ingredient(0, "farine")),
        steps = listOf(Step(UUID.randomUUID(), 0, "Fondre le beurre", null)),
        cookedCount = 3, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `l ingredient vise est remplace, analyse, a la meme place`() {
        val beurre = recipe.ingredients.first { it.name == "beurre" }
        val changed = RecipeSubstitution.apply(recipe, 1, "80 g d'huile neutre", now = now)!!
        val replaced = changed.ingredients.single { it.id == beurre.id }
        assertEquals(80.0, replaced.quantity)
        assertEquals("80 g d'huile neutre", replaced.originalText)
        assertEquals(1, replaced.position)
        assertEquals("farine", changed.ingredients.single { it.id != beurre.id }.name)
        assertEquals(recipe.steps, changed.steps)
        assertEquals(now, changed.updatedAt)
    }

    @Test
    fun `meme ingredient, autre quantite - l etape qui la cite suit`() {
        val listed = recipe.copy(
            ingredients = recipe.ingredients.map { if (it.name == "beurre") it.copy(quantity = 100.0) else it },
            steps = listOf(Step(UUID.randomUUID(), 0, "Fondre 100 g de beurre", null))
        ).let { r -> r.copy(ingredients = r.ingredients.map { it.copy(unit = UnitCode.G) }) }
        val changed = RecipeSubstitution.apply(listed, 1, "80 g de beurre", now = now)!!
        assertEquals("Fondre 80 g de beurre", changed.steps.single().text)
        // Étape réécrite par l'assistant : son texte est gardé tel quel.
        val steps = mapOf(0 to "Garder 100 g de beurre")
        val rewritten = RecipeSubstitution.apply(listed, 1, "80 g de beurre", steps, now)!!
        assertEquals("Garder 100 g de beurre", rewritten.steps.single().text)
    }

    @Test
    fun `index absent ou texte vide - rien`() {
        assertNull(RecipeSubstitution.apply(recipe, 5, "huile", now = now))
        assertNull(RecipeSubstitution.apply(recipe, 0, "  ", now = now))
    }

    @Test
    fun `copie - ids neufs, titre donne, sans photo, jamais cuisinee`() {
        val copy = RecipeSubstitution.copy(recipe, 0, "farine de riz", "Gâteau (variante)", now = now)!!
        assertNotEquals(recipe.id, copy.id)
        assertEquals("Gâteau (variante)", copy.title)
        assertNull(copy.imagePath)
        assertEquals(0, copy.cookedCount)
        assertEquals(now, copy.createdAt)
        assertEquals(
            emptySet<UUID>(),
            copy.ingredients.map {
                it.id
            }.toSet() intersect recipe.ingredients.map { it.id }.toSet()
        )
        assertNotEquals(recipe.steps.single().id, copy.steps.single().id)
        assertEquals("farine de riz", copy.ingredients.minBy { it.position }.originalText)
    }

    @Test
    fun `etapes reecrites par l IA - texte remplace, index inconnu ou vide ignore`() {
        val twoSteps = recipe.copy(
            steps = listOf(
                Step(UUID.randomUUID(), 1, "Verser le beurre fondu", null),
                Step(UUID.randomUUID(), 0, "Fondre le beurre", null)
            )
        )
        val rewrites = mapOf(0 to " Chauffer l'huile ", 1 to "  ", 7 to "hors recette")
        val changed = RecipeSubstitution.apply(twoSteps, 1, "80 g d'huile neutre", rewrites, now)!!
        assertEquals("Chauffer l'huile", changed.steps.single { it.position == 0 }.text)
        assertEquals("Verser le beurre fondu", changed.steps.single { it.position == 1 }.text)
        val copy = RecipeSubstitution.copy(twoSteps, 1, "80 g d'huile neutre", "Variante", rewrites, now)!!
        assertEquals("Chauffer l'huile", copy.steps.single { it.position == 0 }.text)
    }
}
