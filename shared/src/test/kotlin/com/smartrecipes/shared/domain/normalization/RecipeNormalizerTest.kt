package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.ParsedIngredient
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.ParsedStep
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Tests d'orchestration de la normalisation (design §10.2 étape 4). */
class RecipeNormalizerTest {

    init {
        // Attentes en français (virgule décimale, « c. à s. », « de farine »).
        QuantityFormatter.language = { "fr" }
    }

    private fun sequentialIds(): () -> UUID {
        val counter = AtomicInteger(0)
        return { UUID.fromString("00000000-0000-4000-8000-%012d".format(counter.getAndIncrement())) }
    }

    @Test
    fun `decoupe un ingredient JSON-LD sans quantite structuree`() {
        val parsed = ParsedRecipe(
            title = "  Pain   maison ",
            description = null, servings = 4, prepTimeMin = null, cookTimeMin = null,
            totalTimeMin = null, difficulty = null, cuisine = null, sourceUrl = null,
            sourceName = null, imageUrl = null, language = "fr",
            tags = listOf("Pain", "pain", "Maison"),
            ingredients = listOf(
                ParsedIngredient(
                    group = null,
                    quantity = null,
                    unit = null,
                    name = "200 g de farine",
                    note = null,
                    originalText = "200 g de farine"
                )
            ),
            steps = listOf(ParsedStep(text = "Pétrir puis cuire 25 minutes", timerSeconds = null)),
            confidence = 0.9
        )

        val result = RecipeNormalizer.normalize(parsed, UnitSystem.METRIC, sequentialIds())

        assertEquals("Pain maison", result.title)
        assertEquals(listOf("pain", "maison"), result.tags)

        val ingredient = result.ingredients.single()
        assertEquals(200.0, ingredient.quantity!!, 1e-6)
        assertEquals(UnitCode.G, ingredient.unit)
        assertEquals("farine", ingredient.name)
        assertEquals("farine", ingredient.normalizedName)

        val step = result.steps.single()
        assertEquals(1500, step.timerSeconds)
    }

    @Test
    fun `conserve une unite inconnue avec la quantite, pas dans la note`() {
        val parsed = baseRecipe(
            ParsedIngredient(
                group = null,
                quantity = "2",
                unit = "verres",
                name = "lait",
                note = null,
                originalText = null
            )
        )
        val result = RecipeNormalizer.normalize(parsed, UnitSystem.METRIC, sequentialIds())
        val ingredient = result.ingredients.single()
        assertEquals("lait", ingredient.name)
        assertNull(ingredient.unit)
        assertEquals("verres", ingredient.customUnit)
        assertNull(ingredient.note, "« lait, verres » n'est plus affiché")
        assertEquals("2 verres de lait", IngredientText.line(ingredient))
    }

    @Test
    fun `convertit vers le systeme imperial`() {
        val parsed = baseRecipe(
            ParsedIngredient(
                group = null,
                quantity = "1000",
                unit = "g",
                name = "farine",
                note = null,
                originalText = null
            )
        )
        val result = RecipeNormalizer.normalize(parsed, UnitSystem.IMPERIAL, sequentialIds())
        assertEquals(UnitCode.LB, result.ingredients.single().unit)
    }

    private fun baseRecipe(vararg ingredients: ParsedIngredient) = ParsedRecipe(
        title = "Test", description = null, servings = 2, prepTimeMin = null, cookTimeMin = null,
        totalTimeMin = null, difficulty = null, cuisine = null, sourceUrl = null, sourceName = null,
        imageUrl = null, language = "fr", tags = emptyList(),
        ingredients = ingredients.toList(), steps = emptyList(), confidence = 1.0
    )
}
