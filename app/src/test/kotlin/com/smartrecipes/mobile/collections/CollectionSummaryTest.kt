package com.smartrecipes.mobile.collections

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CollectionSummaryTest {

    private fun recipe(title: String) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = emptyList(), steps = emptyList(), cookedCount = 0,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private fun collection(name: String) = RecipeCollection(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name, emoji = null, color = null,
        coverRecipeId = null, position = 0.0, smartFilter = null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `une recette supprimee de la bibliotheque n est plus comptee`() {
        val tarte = recipe("Tarte")
        val desserts = collection("Desserts")
        val vide = collection("Vide")
        val summaries = summarize(
            collections = listOf(desserts, vide),
            memberships = mapOf(desserts.id to listOf(tarte.id, UUID.randomUUID())),
            library = listOf(tarte)
        )
        assertEquals(listOf("Tarte"), summaries[0].recipes.map { it.title })
        assertEquals(0, summaries[1].recipes.size)
    }

    @Test
    fun `accord du compteur`() {
        assertEquals("Aucune recette", countLabel(0, "recette", "recettes"))
        assertEquals("1 recette", countLabel(1, "recette", "recettes"))
        assertEquals("3 recettes", countLabel(3, "recette", "recettes"))
    }
}
