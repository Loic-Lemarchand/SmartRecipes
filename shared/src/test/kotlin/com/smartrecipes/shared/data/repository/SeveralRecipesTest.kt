package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.domain.model.ParsedIngredient
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.ParsedStep
import com.smartrecipes.shared.domain.model.RecipeChoice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Plusieurs recettes : entrée d'une cuisson enregistrée, passages d'un texte, lots de photos. */
class SeveralRecipesTest {

    private fun parsed(title: String?, vararg names: String) = ParsedRecipe(
        title = title, description = null, servings = null, prepTimeMin = null, cookTimeMin = null,
        totalTimeMin = null, difficulty = null, cuisine = null, sourceUrl = null, sourceName = null, imageUrl = null,
        language = null, tags = emptyList(),
        ingredients = names.map { ParsedIngredient(null, null, null, it, null, null) },
        steps = listOf(ParsedStep("Cuire", null)), confidence = 1.0
    )

    @Test
    fun `entree d'une cuisson - inchangee sans precision, relue avec ses choix sinon`() {
        val none = CookingInputCodec.Details()
        assertEquals("https://a.fr", CookingInputCodec.encode("https://a.fr", none))
        assertEquals("https://a.fr" to none, CookingInputCodec.decode("https://a.fr"))
        val details = CookingInputCodec.Details(
            only = "Tarte « maison »",
            choices = listOf(RecipeChoice("Flan", start = 0, end = 12), RecipeChoice("Tarte", images = listOf(1)))
        )
        val stored = CookingInputCodec.encode("ligne 1\nligne 2", details)
        assertEquals("ligne 1\nligne 2" to details, CookingInputCodec.decode(stored))
    }

    @Test
    fun `passage - titre ajoute s'il manque, bornes invalides ignorees`() {
        val text = "Flan\n4 œufs\nTarte"
        assertEquals("Flan\n4 œufs", RecipeChoice("flan", start = 0, end = 12).passage(text))
        assertEquals("Quiche\n4 œufs", RecipeChoice("Quiche", start = 5, end = 12).passage(text))
        assertNull(RecipeChoice("Flan").passage(text))
        assertNull(RecipeChoice("Flan", start = 5, end = 99).passage(text))
    }

    @Test
    fun `photos en lots - recette a cheval sur deux lots reunie`() {
        val first = ImageBatches.Part((0..5).toList(), parsed("Tarte", "pommes"), emptyList())
        val rest = ImageBatches.Part(listOf(6), parsed(null, "sucre"), emptyList())
        val merged = ImageBatches.merge(listOf(first, rest), single = false)
        assertEquals("Tarte", merged.recipe?.title)
        assertEquals(listOf("pommes", "sucre"), merged.recipe?.ingredients?.map { it.name })
    }

    @Test
    fun `photos en lots - choix numerotes dans tout l'import`() {
        val first = ImageBatches.Part(
            (0..5).toList(),
            null,
            listOf(RecipeChoice("Tarte", images = listOf(0, 1)), RecipeChoice("Flan", images = listOf(5)))
        )
        val second = ImageBatches.Part((6..8).toList(), null, listOf(RecipeChoice("Flan", images = listOf(0))))
        val third = ImageBatches.Part((9..10).toList(), parsed("Soupe", "eau"), emptyList())
        assertEquals(
            listOf(
                RecipeChoice("Tarte", images = listOf(0, 1)),
                RecipeChoice("Flan", images = listOf(5, 6)),
                RecipeChoice("Soupe", images = listOf(9, 10))
            ),
            ImageBatches.merge(listOf(first, second, third), single = false).choices
        )
    }
}
