package com.smartrecipes.shared.domain.usecase.recipe

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.repository.RecipeRepository
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

private class FakeRecipeRepo : RecipeRepository {
    var saved: Recipe? = null
    override fun observeRecipe(id: RecipeId): Flow<Recipe?> = flowOf(null)
    override fun observeAll(): Flow<List<Recipe>> = flowOf(emptyList())
    override suspend fun save(recipe: Recipe) {
        saved = recipe
    }
    override suspend fun softDelete(id: RecipeId) {}
}

class RecipeOriginInvariantsTest {

    private fun recipe(origin: Origin, visibility: Visibility = Visibility.PRIVATE) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = visibility, origin = origin,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = "R", description = null,
        servings = null, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(),
        language = null, ingredients = emptyList(), steps = emptyList(), cookedCount = 0,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `CreateManualRecipe force origin CREATED`() = runBlocking {
        val repo = FakeRecipeRepo()
        // Même si le brouillon prétend IMPORTED, la création force CREATED.
        val result = CreateManualRecipe(repo)(recipe(Origin.IMPORTED))
        assertEquals(Origin.CREATED, result.origin)
        assertEquals(Origin.CREATED, repo.saved!!.origin)
        assertEquals(Visibility.PRIVATE, repo.saved!!.visibility)
    }

    @Test
    fun `EditRecipe conserve l'origin IMPORTED`() = runBlocking {
        val repo = FakeRecipeRepo()
        // L'utilisateur édite une recette IMPORTED en tentant de la passer CREATED : refusé.
        val edited = recipe(Origin.CREATED)
        val result = EditRecipe(repo)(edited, existingOrigin = Origin.IMPORTED)
        assertEquals(Origin.IMPORTED, result.origin)
        assertEquals(Origin.IMPORTED, repo.saved!!.origin)
    }

    @Test
    fun `EditRecipe conserve l'origin CREATED`() = runBlocking {
        val repo = FakeRecipeRepo()
        val result = EditRecipe(repo)(recipe(Origin.CREATED), existingOrigin = Origin.CREATED)
        assertEquals(Origin.CREATED, result.origin)
    }
}
