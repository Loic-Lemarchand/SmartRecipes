package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** « Ajouter aux courses » depuis la fiche : ingrédients cochés exclus, portions affichées. */
class RecipeShoppingTest {

    private val farine = ingredient("farine", 200.0, UnitCode.G)
    private val oeufs = ingredient("oeuf", 3.0, UnitCode.PIECE)
    private val sel = ingredient("sel", null, null)

    @Test
    fun `les ingredients coches ne partent pas dans la liste`() {
        val selection = RecipeShopping.selection(recipe(servings = 4), have = setOf(oeufs.id), servings = 4)!!
        assertEquals(listOf("farine", "sel"), selection.recipe.ingredients.map { it.name })
        assertEquals(4, selection.servings)
    }

    @Test
    fun `les quantites suivent le nombre de personnes affiche`() {
        val selection = RecipeShopping.selection(recipe(servings = 4), have = emptySet(), servings = 8)!!
        val items = ShoppingListMerger(AisleClassifier.fromResources()).merge(listOf(selection))
        assertEquals(400.0, items.single { it.normalizedName == "farine" }.quantity!!, 1e-6)
        assertEquals(6.0, items.single { it.normalizedName == "oeuf" }.quantity!!, 1e-6)
    }

    @Test
    fun `portions inconnues, quantites de la recette telles quelles`() {
        val selection = RecipeShopping.selection(recipe(servings = null), have = emptySet(), servings = 0)!!
        assertEquals(1, selection.servings)
        val items = ShoppingListMerger(AisleClassifier.fromResources()).merge(listOf(selection))
        assertEquals(200.0, items.single { it.normalizedName == "farine" }.quantity!!, 1e-6)
    }

    @Test
    fun `tout est coche, rien a ajouter`() {
        val all = setOf(farine.id, oeufs.id, sel.id)
        assertNull(RecipeShopping.selection(recipe(servings = 4), have = all, servings = 4))
    }

    @Test
    fun `les ingredients coches vont dans le frigo`() {
        val recipe = recipe(servings = 4)
        assertEquals(listOf("oeuf", "sel"), RecipeShopping.owned(recipe, have = setOf(sel.id, oeufs.id)))
        assertEquals(emptyList<String>(), RecipeShopping.owned(recipe, have = emptySet()))
    }

    private fun ingredient(name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        id = UUID.randomUUID(), position = 0, group = null, quantity = quantity,
        quantityMax = null, unit = unit, name = name, note = null, originalText = null,
        normalizedName = IngredientNameNormalizer.normalize(name)
    )

    private fun recipe(servings: Int?) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = "Crêpes", description = null, servings = servings,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = listOf(farine, oeufs, sel), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
