package com.smartrecipes.shared.domain.usecase.collection

import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.CollectionRepository
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CreateCollectionWithRecipesTest {

    private class FakeCollections(private val signedIn: Boolean = true) : CollectionRepository {
        val collections = mutableListOf<RecipeCollection>()
        val links = mutableMapOf<CollectionId, MutableList<RecipeId>>()

        override fun observeAll(): Flow<List<RecipeCollection>> = MutableStateFlow(collections.toList())
        override suspend fun save(collection: RecipeCollection) = Unit
        override suspend fun addRecipe(collectionId: CollectionId, recipeId: RecipeId) {
            val list = links.getOrPut(collectionId) { mutableListOf() }
            if (recipeId !in list) list += recipeId
        }
        override suspend fun removeRecipe(collectionId: CollectionId, recipeId: RecipeId) = Unit
        override suspend fun softDelete(id: CollectionId) = Unit
        override fun observeMemberships(): Flow<Map<CollectionId, List<RecipeId>>> = MutableStateFlow(links.toMap())
        override suspend fun create(name: String, emoji: String?, color: String?): RecipeCollection? {
            if (!signedIn) return null
            val now = Instant.EPOCH
            return RecipeCollection(
                id = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name, emoji = emoji, color = color,
                coverRecipeId = null, position = 1.0, smartFilter = null, createdAt = now, updatedAt = now
            ).also { collections += it }
        }
    }

    private fun useCase(repo: FakeCollections) =
        CreateCollectionWithRecipes(CreateCollection(repo), AddRecipeToCollection(repo))

    @Test
    fun `cree la collection sans emoji et y range chaque recette une fois`() = runTest {
        val repo = FakeCollections()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()

        val created = useCase(repo)("  Desserts ", listOf(a, b, a))!!

        assertEquals("Desserts", created.name)
        assertNull(created.emoji)
        assertEquals(listOf(a, b), repo.links[created.id])
    }

    @Test
    fun `nom vide ou personne de connecte - rien n'est cree`() = runTest {
        val blank = FakeCollections()
        assertNull(useCase(blank)("   ", listOf(UUID.randomUUID())))
        assertTrue(blank.collections.isEmpty())

        val guest = FakeCollections(signedIn = false)
        assertNull(useCase(guest)("Desserts", listOf(UUID.randomUUID())))
        assertTrue(guest.links.isEmpty())
    }

    @Test
    fun `sans recette - collection vide creee`() = runTest {
        val repo = FakeCollections()
        val created = useCase(repo)("Apéros", emptyList())!!
        assertTrue(repo.links[created.id].isNullOrEmpty())
    }
}
