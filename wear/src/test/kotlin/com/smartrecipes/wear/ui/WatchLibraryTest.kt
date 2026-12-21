package com.smartrecipes.wear.ui

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Bibliothèque de la montre : tri, listes et recherche. */
class WatchLibraryTest {

    private val recipes = WatchFixtures.recipes
    private val crepes = WatchFixtures.crepes

    private fun library(cookingHere: Boolean = false) = WatchLibrary.of(
        all = recipes,
        states = listOf(
            WatchFixtures.state(crepes, favorite = true, cookedAt = Instant.ofEpochSecond(10), step = 1),
            WatchFixtures.state(recipes[2], cookedAt = Instant.ofEpochSecond(20))
        ),
        collections = listOf(WatchFixtures.collection(50, "Hiver", 2.0), WatchFixtures.collection(51, "Goûter", 1.0)),
        memberships = mapOf(WatchFixtures.id(50) to listOf(recipes[3].id, recipes[1].id)),
        cookingHere = cookingHere
    )

    @Test
    fun `les listes sont triees et remplies`() {
        val library = library()
        assertEquals(listOf(recipes[1], crepes, recipes[2], recipes[3]), library.recipes)
        assertEquals(listOf(crepes), library.favorites)
        assertEquals(listOf(recipes[2], crepes), library.recent)
        assertEquals(listOf("Goûter", "Hiver"), library.collections.map { it.title })
        assertEquals(listOf(recipes[1], recipes[3]), library.collections[1].recipes)
        assertEquals(1, library.resume?.step)
    }

    @Test
    fun `rien a reprendre quand une cuisine est en cours ici`() = assertNull(library(cookingHere = true).resume)

    @Test
    fun `la recherche ignore accents et ligatures, dans le titre et les ingredients`() {
        val library = library()
        assertEquals(listOf(recipes[1]), library.search("boeuf"))
        assertEquals(listOf(crepes), library.search("CREPES chandeleur"))
        assertEquals(listOf(recipes[1]), library.search("carotte"))
        assertEquals(emptyList<Any>(), library.search("sushi"))
        assertEquals(library.recipes, library.search("  "))
    }
}
