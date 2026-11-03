package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** Tests de fusion de liste de courses avec les exemples chiffrés de design §11.6. */
class ShoppingListMergerTest {

    private lateinit var merger: ShoppingListMerger

    @BeforeEach
    fun setUp() {
        merger = ShoppingListMerger(AisleClassifier.fromResources())
    }

    @Test
    fun `fusionne 200 g et 0,5 kg de farine en 700 g`() {
        val items = merger.merge(
            listOf(
                selection(ingredient("farine", 200.0, UnitCode.G)),
                selection(ingredient("farine", 0.5, UnitCode.KG)),
            ),
        )
        val farine = items.single { it.normalizedName == "farine" }
        assertEquals(UnitCode.G, farine.unit)
        assertEquals(700.0, farine.quantity!!, 1e-6)
    }

    @Test
    fun `fusionne 1,2 kg et 300 g en 1,5 kg`() {
        val items = merger.merge(
            listOf(
                selection(ingredient("sucre", 1.2, UnitCode.KG)),
                selection(ingredient("sucre", 300.0, UnitCode.G)),
            ),
        )
        val sucre = items.single { it.normalizedName == "sucre" }
        assertEquals(UnitCode.KG, sucre.unit)
        assertEquals(1.5, sucre.quantity!!, 1e-6)
    }

    @Test
    fun `fusionne les comptes 2 oeufs et 1 oeuf en 3`() {
        val items = merger.merge(
            listOf(
                selection(ingredient("oeuf", 2.0, UnitCode.PIECE)),
                selection(ingredient("oeuf", 1.0, UnitCode.PIECE)),
            ),
        )
        val oeuf = items.single { it.normalizedName == "oeuf" }
        assertEquals(UnitCode.PIECE, oeuf.unit)
        assertEquals(3.0, oeuf.quantity!!, 1e-6)
    }

    @Test
    fun `grandeurs differentes de meme ingredient restent sur deux lignes`() {
        val items = merger.merge(
            listOf(
                selection(ingredient("ail", 2.0, UnitCode.CLOVE)),
                selection(ingredient("ail", 1.0, UnitCode.TSP)),
            ),
        )
        assertEquals(2, items.count { it.normalizedName == "ail" })
    }

    @Test
    fun `ingredients sans quantite fusionnent en une ligne`() {
        val items = merger.merge(
            listOf(
                selection(ingredient("sel", null, null)),
                selection(ingredient("sel", null, null)),
            ),
        )
        val sel = items.single { it.normalizedName == "sel" }
        assertEquals(null, sel.quantity)
    }

    @Test
    fun `mise a l'echelle des portions`() {
        // Recette 4 portions demandée pour 6 : 200 g -> 300 g.
        val recipe = recipe(ingredient("farine", 200.0, UnitCode.G), servings = 4)
        val items = merger.merge(listOf(RecipeSelection(recipe, servings = 6)))
        assertEquals(300.0, items.single().quantity!!, 1e-6)
    }

    @Test
    fun `les pantry_staples sont ignores`() {
        val items = merger.merge(
            selections = listOf(selection(ingredient("sel", null, null))),
            pantryStaples = setOf("sel"),
        )
        assertEquals(0, items.size)
    }

    // --- Fabriques ---

    private fun ingredient(name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        id = UUID.randomUUID(), position = 0, group = null, quantity = quantity,
        quantityMax = null, unit = unit, name = name, note = null, originalText = null,
        normalizedName = IngredientNameNormalizer.normalize(name),
    )

    private fun selection(ingredient: Ingredient, servings: Int = 4): RecipeSelection =
        RecipeSelection(recipe(ingredient, servings), servings)

    private fun recipe(ingredient: Ingredient, servings: Int) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = "R", description = null, servings = servings,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = listOf(ingredient), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )
}
