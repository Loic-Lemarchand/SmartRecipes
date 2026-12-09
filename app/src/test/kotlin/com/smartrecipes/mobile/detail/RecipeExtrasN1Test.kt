package com.smartrecipes.mobile.detail

import com.smartrecipes.shared.domain.model.RecipeCollection
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Source cliquable, notes personnelles et collections depuis la fiche (N12 à N14). */
class RecipeExtrasN1Test {

    @Test
    fun `seules les adresses web sont ouvertes`() {
        assertEquals("https://exemple.fr/a", webUrl(" https://exemple.fr/a "))
        assertNull(webUrl("javascript:alert(1)"))
        assertNull(webUrl("Livre de mamie"))
        assertNull(webUrl(null))
        assertEquals("marmiton.org", sourceHost("https://www.marmiton.org/recettes/x"))
    }

    @Test
    fun `toucher l etoile choisie retire la note`() {
        assertEquals(4, PersonalNotes.nextRating(null, 4))
        assertEquals(2, PersonalNotes.nextRating(4, 2))
        assertNull(PersonalNotes.nextRating(4, 4))
        assertNull(PersonalNotes.nextRating(null, 6))
    }

    @Test
    fun `notes vides effacees, longues coupees`() {
        assertNull(PersonalNotes.clean("   "))
        assertEquals("Moins de sucre", PersonalNotes.clean(" Moins de sucre \n"))
        assertEquals(PersonalNotes.MAX_LENGTH, PersonalNotes.clean("a".repeat(20_000))?.length)
    }

    @Test
    fun `collections cochees si elles contiennent la recette`() {
        val recipe = UUID.randomUUID()
        val desserts = collection("Desserts")
        val rapide = collection("Rapide")
        val choices = collectionChoices(listOf(desserts, rapide), mapOf(desserts.id to listOf(recipe)), recipe)
        assertEquals(listOf(true, false), choices.map { it.member })
        assertEquals(listOf("Desserts", "Rapide"), choices.map { it.collection.name })
    }

    private fun collection(name: String) = RecipeCollection(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name, emoji = null, color = null,
        coverRecipeId = null, position = 0.0, smartFilter = null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
