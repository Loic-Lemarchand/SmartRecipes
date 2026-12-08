package com.smartrecipes.mobile.collections

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Vignette d'une collection : photos des 4 recettes les plus cuisinées, choix gardé jusqu'au lancement suivant. */
class CollectionCoversTest {

    private val collection = UUID.randomUUID()

    private fun recipe(title: String, cooked: Int, image: Boolean = true) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null,
        imagePath = if (image) "owner/$title.webp" else null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = emptyList(), steps = emptyList(), cookedCount = cooked,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `les 4 plus cuisinees avec photo, dans l ordre`() {
        val recipes = listOf(
            recipe("a", 1),
            recipe("b", 9),
            recipe("c", 5),
            recipe("sans-photo", 50, image = false),
            recipe("d", 7),
            recipe("e", 3)
        )
        val picked = CollectionCovers().pick(collection, recipes).map { it.title }
        assertEquals(listOf("b", "d", "c", "e"), picked)
    }

    @Test
    fun `aucune photo, aucune couverture`() {
        assertEquals(emptyList<Recipe>(), CollectionCovers().pick(collection, listOf(recipe("a", 3, image = false))))
    }

    @Test
    fun `le choix ne bouge pas pendant que l application tourne`() {
        val covers = CollectionCovers()
        val recipes = listOf(recipe("a", 4), recipe("b", 3), recipe("c", 2), recipe("d", 1), recipe("e", 0))
        covers.pick(collection, recipes)
        // « e » est cuisinée 10 fois pendant la session : la vignette attend le prochain lancement.
        val later = recipes.map { if (it.title == "e") it.copy(cookedCount = 10) else it }
        assertEquals(listOf("a", "b", "c", "d"), covers.pick(collection, later).map { it.title })
        // Nouveau lancement : nouveau choix.
        assertEquals(listOf("e", "a", "b", "c"), CollectionCovers().pick(collection, later).map { it.title })
    }

    @Test
    fun `une recette retiree de la collection est remplacee tout de suite`() {
        val covers = CollectionCovers()
        val recipes = listOf(recipe("a", 4), recipe("b", 3), recipe("c", 2), recipe("d", 1), recipe("e", 0))
        covers.pick(collection, recipes)
        val withoutB = recipes.filterNot { it.title == "b" }
        assertEquals(listOf("a", "c", "d", "e"), covers.pick(collection, withoutB).map { it.title })
    }

    @Test
    fun `une nouvelle photo complete une couverture incomplete`() {
        val covers = CollectionCovers()
        val first = listOf(recipe("a", 2), recipe("b", 1))
        covers.pick(collection, first)
        val withNew = first + recipe("c", 0)
        assertEquals(listOf("a", "b", "c"), covers.pick(collection, withNew).map { it.title })
    }
}
