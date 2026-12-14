package com.smartrecipes.mobile.library

import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.usecase.collection.CreateCollection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** S32 : nom proposé pour une collection faite des étiquettes choisies. */
class CollectionNameForTest {

    private fun state(selected: Set<String>, vararg tags: String) = LibraryUiState(
        tags = tags.map { TagCount(it, 1) },
        selectedTags = selected,
        loading = false
    )

    @Test
    fun `une etiquette, premiere lettre en majuscule`() {
        val s = state(emptySet(), "végétarien", "rapide")
        val selected = s.copy(selectedTags = setOf(TagVocabulary.key("végétarien")))
        assertEquals("Végétarien", collectionNameFor(selected))
    }

    @Test
    fun `plusieurs etiquettes jointes, nom limite`() {
        val long = "x".repeat(70)
        val keys = listOf("rapide", long).map { TagVocabulary.key(it) }.toSet()
        val name = collectionNameFor(state(keys, "rapide", long))
        assertTrue(name.startsWith("Rapide · x"))
        assertEquals(CreateCollection.MAX_NAME, name.length)
    }
}
