package com.smartrecipes.shared.domain.pricing

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Prix estimés : catalogue, conversions, portions, couverture, prix de l'utilisateur. */
class CostEstimatorTest {

    private val catalog = PriceCatalog.fromJson(
        """
        {"version": "test", "items": [
          {"key": "tomate", "keywords": ["tomate"], "exclude": ["concentre de tomate"], "basis": "KG",
           "price": 3.0, "pieceGrams": 120, "source": "INSEE", "asOf": "2026-10"},
          {"key": "beurre", "keywords": ["beurre"], "exclude": ["beurre de cacahuete"], "basis": "KG",
           "price": 10.0, "densityGPerMl": 0.9, "source": "OPEN_PRICES"},
          {"key": "lait", "keywords": ["lait"], "exclude": ["lait de coco"], "basis": "L", "price": 1.2},
          {"key": "oeuf", "keywords": ["oeuf"], "basis": "PIECE", "price": 0.3, "pieceGrams": 60},
          {"key": "ail", "keywords": ["ail"], "basis": "KG", "price": 8.0},
          {"key": "sel", "keywords": ["sel", "poivre", "eau"], "skip": true}
        ]}
        """.trimIndent()
    )
    private val estimator = CostEstimator(catalog)

    private fun query(name: String, quantity: Double?, unit: UnitCode?, max: Double? = null, custom: String? = null) =
        PriceQuery(name, IngredientNameNormalizer.normalize(name), quantity, max, unit, custom)

    private fun cost(line: LineCost) = (line as LineCost.Estimated).cost

    @Test
    fun `masse, volume, pieces et densite`() {
        assertEquals(1.5, cost(estimator.line(query("tomates", 500.0, UnitCode.G))), 1e-9)
        assertEquals(0.72, cost(estimator.line(query("tomates", 2.0, null))), 1e-9, "2 × 120 g")
        assertEquals(0.6, cost(estimator.line(query("lait", 50.0, UnitCode.CL))), 1e-9)
        assertEquals(0.135, cost(estimator.line(query("beurre", 1.0, UnitCode.TBSP))), 1e-9, "15 ml × 0,9")
        assertEquals(0.9, cost(estimator.line(query("œufs", 3.0, UnitCode.PIECE))), 1e-9)
        assertEquals(0.12, cost(estimator.line(query("ail", 3.0, UnitCode.CLOVE))), 1e-9, "3 × 5 g")
    }

    @Test
    fun `fourchette au milieu, unite hors catalogue, exclusions`() {
        assertEquals(0.54, cost(estimator.line(query("tomates", 1.0, null, max = 2.0))), 1e-9, "1,5 × 120 g")
        assertEquals(0.24, cost(estimator.line(query("lait", 1.0, null, custom = "verre"))), 1e-9)
        assertTrue(estimator.line(query("concentré de tomate", 1.0, UnitCode.TBSP)) is LineCost.Unknown)
        assertTrue(estimator.line(query("lait de coco", 20.0, UnitCode.CL)) is LineCost.Unknown)
    }

    @Test
    fun `apostrophe typographique et estimation web`() {
        val web = PriceCatalog.fromJson(
            """
            {"items": [
              {"key": "huile d olive", "keywords": ["huile d olive"], "basis": "L", "price": 9.0},
              {"key": "cepe", "keywords": ["cepe"], "basis": "KG", "price": 40.0, "source": "WEB",
               "confidence": "LOW", "asOf": "2026-12"}
            ]}
            """.trimIndent()
        )
        assertEquals("huile d olive", web.find(IngredientNameNormalizer.normalize("huile d’olive"))?.key)
        assertEquals("huile d olive", web.find(IngredientNameNormalizer.normalize("huile d'olive vierge"))?.key)
        val line = CostEstimator(web).line(query("cèpes", 200.0, UnitCode.G)) as LineCost.Estimated
        assertEquals(8.0, line.cost, 1e-9)
        assertEquals(PriceSource.WEB, line.entry.source)
    }

    @Test
    fun `inconnu, sans quantite ou non convertible, jamais d erreur`() {
        assertTrue(estimator.line(query("safran", 1.0, UnitCode.G)) is LineCost.Unknown)
        assertTrue(estimator.line(query("tomates", null, null)) is LineCost.Unknown)
        assertTrue(estimator.line(query("lait", 2.0, UnitCode.PIECE)) is LineCost.Unknown)
        assertTrue(estimator.line(query("sel", 1.0, UnitCode.PINCH)) is LineCost.Skipped)
    }

    @Test
    fun `recette - par portion, portions doublees, sel hors couverture`() {
        val recipe = recipe(
            servings = 4,
            ingredient("tomates", 1000.0, UnitCode.G),
            ingredient("beurre", 50.0, UnitCode.G),
            ingredient("sel", null, null),
            ingredient("safran", 1.0, UnitCode.G)
        )
        val four = estimator.recipe(recipe, servings = null)
        assertEquals(3.5, four.total, 1e-9)
        assertEquals(0.875, four.perServing!!, 1e-9)
        assertEquals(2, four.estimated)
        assertEquals(3, four.considered)
        assertTrue(four.displayable, "2 sur 3 ≥ 60 %")
        assertEquals(7.0, estimator.recipe(recipe, servings = 8).total, 1e-9)
        assertEquals(setOf(PriceSource.INSEE, PriceSource.OPEN_PRICES), four.sources)
    }

    @Test
    fun `moins de 60 pour cent estimes, rien a afficher`() {
        val recipe = recipe(
            servings = 2,
            ingredient("tomates", 500.0, UnitCode.G),
            ingredient("safran", 1.0, UnitCode.G),
            ingredient("vanille", 1.0, UnitCode.PIECE)
        )
        assertFalse(estimator.recipe(recipe, null).displayable)
        assertFalse(CostEstimator(PriceCatalog.EMPTY).recipe(recipe, null).displayable)
    }

    @Test
    fun `prix de l utilisateur prioritaire`() {
        val mine = CostEstimator(catalog, userPrices = mapOf("tomate" to 5.0))
        val line = mine.line(query("tomates", 1.0, UnitCode.KG)) as LineCost.Estimated
        assertEquals(5.0, line.cost, 1e-9)
        assertEquals(PriceSource.USER, line.entry.source)
    }

    @Test
    fun `mes prix par rapport a la moyenne, sauf les prix saisis`() {
        val dearer = CostEstimator(catalog, userPrices = mapOf("beurre" to 20.0), averageAdjustPercent = 20)
        assertEquals(3.6, cost(dearer.line(query("tomates", 1.0, UnitCode.KG))), 1e-9)
        assertEquals(1.0, cost(dearer.line(query("beurre", 50.0, UnitCode.G))), 1e-9)
        val cheaper = CostEstimator(catalog, averageAdjustPercent = -20)
        assertEquals(2.4, cost(cheaper.line(query("tomates", 1.0, UnitCode.KG))), 1e-9)
        val capped = CostEstimator(catalog, averageAdjustPercent = 500)
        assertEquals(4.5, cost(capped.line(query("tomates", 1.0, UnitCode.KG))), 1e-9)
    }

    @Test
    fun `liste de courses - articles non coches seulement`() {
        val items = listOf(
            item("tomates", 1.0, UnitCode.KG),
            item("lait", 1.0, UnitCode.L, checked = true),
            item("safran", 1.0, null)
        )
        val estimate = estimator.shopping(items)
        assertEquals(3.0, estimate.total, 1e-9)
        assertEquals(1, estimate.unknown)
        assertNull(estimate.perServing)
    }

    @Test
    fun `prix de chaque ligne, par identifiant`() {
        val tomates = ingredient("tomates", 1000.0, UnitCode.G)
        val sel = ingredient("sel", null, null)
        val byIngredient = estimator.recipeLines(recipe(4, tomates, sel), servings = 8)
        assertEquals(6.0, cost(byIngredient.getValue(tomates.id)), 1e-9)
        assertTrue(byIngredient.getValue(sel.id) is LineCost.Skipped)

        val lait = item("lait", 1.0, UnitCode.L, checked = true)
        val kilo = item("tomates", 1.0, UnitCode.KG)
        val byItem = estimator.shoppingLines(listOf(kilo, lait))
        assertEquals(3.0, cost(byItem.getValue(kilo.id)), 1e-9)
        assertFalse(lait.id in byItem, "article coché : rien à chiffrer")
    }

    private fun ingredient(name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        UUID.randomUUID(), 0, null, quantity, null, unit, name, null, null, IngredientNameNormalizer.normalize(name)
    )

    private fun recipe(servings: Int, vararg ingredients: Ingredient) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = "Test", description = null,
        servings = servings, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null,
        difficulty = Difficulty.EASY, cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = ingredients.toList(), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private fun item(name: String, quantity: Double?, unit: UnitCode?, checked: Boolean = false) = ShoppingItem(
        id = UUID.randomUUID(), listId = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name,
        normalizedName = IngredientNameNormalizer.normalize(name), quantity = quantity, unit = unit,
        aisle = Aisle.OTHER, isChecked = checked, isManual = true, inPantry = false, note = null,
        sourceRecipeIds = emptyList(), createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
