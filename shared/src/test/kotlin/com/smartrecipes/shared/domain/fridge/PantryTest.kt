package com.smartrecipes.shared.domain.fridge

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.shopping.AisleClassifier
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Mon frigo comme placard : ce qui y est ne part pas dans la liste ; les achats y entrent. */
class PantryTest {

    private fun ingredient(name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        UUID.randomUUID(), 0, null, quantity, null, unit, name, null, null, IngredientNameNormalizer.normalize(name)
    )

    private val crepes = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = "Crêpes", description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = listOf(
            ingredient("farine", 250.0, UnitCode.G),
            ingredient("œufs", 3.0, UnitCode.PIECE),
            ingredient("lait", 500.0, UnitCode.ML)
        ),
        steps = emptyList(), cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `ce qui est dans le frigo ne part pas dans la liste`() {
        val selection = listOf(RecipeSelection(crepes, 4))
        val skip = Pantry.inFridge(selection, listOf("Œuf", "lait demi-écrémé"))
        val names = ShoppingListMerger(AisleClassifier.fromResources()).merge(selection, pantryStaples = skip)
            .map { it.normalizedName }
        assertEquals(listOf("farine"), names)
    }

    @Test
    fun `frigo vide, rien n est saute`() {
        assertEquals(emptySet<String>(), Pantry.inFridge(listOf(RecipeSelection(crepes, 4)), emptyList()))
    }

    @Test
    fun `achats ranges dans le frigo, sans doublon`() {
        assertEquals(
            listOf("Lait", "tomates", "farine"),
            Pantry.withBought(listOf("Lait", "tomates"), listOf("lait", "farine", " ", "Farine"))
        )
    }
}
