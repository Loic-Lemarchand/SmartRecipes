package com.smartrecipes.shared.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

/** Vérifie les trois vecteurs fixes de design §4.3. */
class DeterministicIdsTest {

    @Test
    fun `vecteur public RFC - python org dans NAMESPACE_DNS`() {
        val namespaceDns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8")
        val result = DeterministicIds.uuidV5(namespaceDns, "python.org")
        assertEquals(UUID.fromString("886313e1-3b8a-5372-9b90-0c9aee199e5d"), result)
    }

    @Test
    fun `userRecipeState produit le vecteur attendu`() {
        val ownerId = UUID.fromString("11111111-1111-4111-8111-111111111111")
        val recipeId = UUID.fromString("22222222-2222-4222-8222-222222222222")
        val result = DeterministicIds.userRecipeState(ownerId, recipeId)
        assertEquals(UUID.fromString("4724a2df-7760-581e-b82e-a6c0f464e7ac"), result)
    }

    @Test
    fun `collectionRecipe produit le vecteur attendu`() {
        val collectionId = UUID.fromString("33333333-3333-4333-8333-333333333333")
        val recipeId = UUID.fromString("22222222-2222-4222-8222-222222222222")
        val result = DeterministicIds.collectionRecipe(collectionId, recipeId)
        assertEquals(UUID.fromString("3689fe6f-e069-5fb3-8716-3acda2734787"), result)
    }
}
