package com.smartrecipes.mobile.library

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryFilteringTest {

    private fun recipe(
        title: String = "Tarte",
        total: Int? = null,
        prep: Int? = null,
        cook: Int? = null,
        diet: Set<DietFlag> = emptySet(),
        tags: List<String> = emptyList(),
        ingredients: List<String> = emptyList()
    ) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = prep, cookTimeMin = cook, totalTimeMin = total, difficulty = null, cuisine = null,
        imagePath = null, thumbPath = null, tags = tags, dietFlags = diet, language = "fr",
        ingredients = ingredients.mapIndexed { i, name ->
            Ingredient(
                id = UUID.randomUUID(), position = i, group = null, quantity = null, quantityMax = null,
                unit = null, name = name, note = null, originalText = null
            )
        },
        steps = emptyList(), cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `duree totale, sinon preparation plus cuisson`() {
        assertEquals(45, LibraryViewModel.totalMinutes(recipe(total = 45, prep = 10, cook = 10)))
        assertEquals(35, LibraryViewModel.totalMinutes(recipe(prep = 15, cook = 20)))
        assertNull(LibraryViewModel.totalMinutes(recipe()))
    }

    @Test
    fun `filtres = etiquettes de la recette, toutes requises, sans accents ni casse`() {
        val tarte = recipe(tags = listOf("Dessert", "végétarien", "rapide"))
        assertTrue(LibraryViewModel.matchesTags(tarte, emptySet()), "aucun filtre : tout passe")
        assertTrue(LibraryViewModel.matchesTags(tarte, setOf(TagVocabulary.key("dessert"))))
        assertTrue(
            LibraryViewModel.matchesTags(tarte, setOf(TagVocabulary.key("Vegetarien"), TagVocabulary.key("rapide")))
        )
        assertFalse(LibraryViewModel.matchesTags(tarte, setOf(TagVocabulary.key("dessert"), TagVocabulary.key("four"))))
        assertFalse(
            LibraryViewModel.matchesTags(recipe(), setOf(TagVocabulary.key("dessert"))),
            "sans étiquette : exclue"
        )
    }

    @Test
    fun `etiquettes de la bibliotheque, les plus employees d abord`() {
        val counts = LibraryViewModel.tagCounts(
            listOf(
                recipe(tags = listOf("plat", "poulet")),
                recipe(tags = listOf("Plat", "rapide")),
                recipe(tags = listOf("dessert"))
            )
        )
        assertEquals(
            listOf("plat" to 2, "dessert" to 1, "poulet" to 1, "rapide" to 1),
            counts.map { it.tag to it.count }
        )
    }

    @Test
    fun `recherche - chaque mot doit correspondre`() {
        val r = recipe(title = "Poulet au curry", ingredients = listOf("lait de coco"))
        assertTrue(LibraryViewModel.matchesQuery(r, "curry coco"))
        assertFalse(LibraryViewModel.matchesQuery(r, "curry boeuf"))
    }

    @Test
    fun `recherche sans accents ni casse sur titre, tags et ingredients`() {
        val r = recipe(title = "Crème brûlée", tags = listOf("Dessert"), ingredients = listOf("Gousse de vanille"))
        assertTrue(LibraryViewModel.matchesQuery(r, "creme BRULEE"))
        assertTrue(LibraryViewModel.matchesQuery(r, "dessert"))
        assertTrue(LibraryViewModel.matchesQuery(r, "vanille"))
        assertTrue(LibraryViewModel.matchesQuery(r, "  "))
        assertFalse(LibraryViewModel.matchesQuery(r, "chocolat"))
    }
}
