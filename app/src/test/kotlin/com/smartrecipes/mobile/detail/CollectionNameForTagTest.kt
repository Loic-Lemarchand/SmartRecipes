package com.smartrecipes.mobile.detail

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CollectionNameForTagTest {

    @Test
    fun `majuscule initiale, espaces retires`() {
        assertEquals("Dessert", collectionNameForTag("  dessert "))
        assertEquals("Été", collectionNameForTag("été"))
    }

    @Test
    fun `nom limite a 60 caracteres`() {
        assertEquals(60, collectionNameForTag("a".repeat(80)).length)
    }
}
