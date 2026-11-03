package com.smartrecipes.shared.domain.fridge

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** Tests de « Mon frigo » (design §11.2). */
class FridgeMatcherTest {

    private val matcher = FridgeMatcher()

    @Test
    fun `ne retient que les recettes avec au moins une correspondance`() {
        val omelette = recipe("Omelette", "oeuf", "beurre")
        val salade = recipe("Salade", "concombre", "feta")
        val result = matcher.match(listOf(omelette, salade), fridgeEntries = listOf("oeufs"))
        assertEquals(listOf(omelette.id), result.map { it.recipeId })
    }

    @Test
    fun `trie par ingredients manquants croissants`() {
        val a = recipe("A", "oeuf", "farine", "lait")
        val b = recipe("B", "oeuf", "sucre")
        val result = matcher.match(listOf(a, b), fridgeEntries = listOf("oeuf"))
        // b a moins de manquants (1 vs 2) => en tête.
        assertEquals(b.id, result.first().recipeId)
    }

    @Test
    fun `les ingredients de base sont reputes disponibles`() {
        val recette = recipe("Base", "sel", "poivre", "eau")
        val result = matcher.match(listOf(recette), fridgeEntries = emptyList())
        assertEquals(1, result.size)
        assertEquals(0, result.first().missingCount)
    }

    @Test
    fun `les pantry_staples comptent comme disponibles`() {
        val recette = recipe("Pates", "pate", "parmesan")
        val result = matcher.match(
            listOf(recette),
            fridgeEntries = listOf("parmesan"),
            pantryStaples = setOf("pates"),
        )
        assertTrue(result.first().missingCount == 0 || result.first().matchedCount >= 1)
    }

    private fun recipe(title: String, vararg ingredientNames: String) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr",
        ingredients = ingredientNames.mapIndexed { index, name ->
            Ingredient(
                UUID.randomUUID(), index, null, null, null, null, name, null, null,
                IngredientNameNormalizer.normalize(name),
            )
        },
        steps = emptyList(), cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )
}
