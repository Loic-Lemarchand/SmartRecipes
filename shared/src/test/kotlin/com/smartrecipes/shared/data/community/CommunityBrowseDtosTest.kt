package com.smartrecipes.shared.data.community

import com.smartrecipes.shared.domain.community.CommunityCopies
import com.smartrecipes.shared.domain.community.SavedCopy
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.UnitCode
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Contenu public (écrit par community-publish), cartes des listes et copie privée. */
class CommunityBrowseDtosTest {

    init {
        // Textes enregistrés attendus en français.
        com.smartrecipes.shared.i18n.ContentDefaults.language = { "fr" }
    }

    private val content = Json.decodeFromString(
        JsonElement.serializer(),
        """{"format":1,"title":"Crêpes de Mamie","description":null,"servings":4,"prep_time":10,"cook_time":15,
           "total_time":25,"difficulty":"EASY","cuisine":null,"tags":["dessert","œufs"],"diet_flags":["VEGETARIAN","X"],
           "language":"fr","origin":"IMPORTED","source_url":"https://www.marmiton.org/crepes","source_name":"marmiton.org",
           "ingredients":[{"group_name":null,"quantity":250,"quantity_max":null,"unit":"G","name":"farine","note":null},
                          {"group_name":"Garniture","quantity":3,"quantity_max":4,"unit":"pots","name":"confiture",
                           "note":"au choix"},
                          {"name":"  "}],
           "steps":[{"text":"Mélanger.","timer_seconds":null},{"text":"Cuire.","timer_seconds":120},"Servir."],
           "thumb_path":"v/a_thumb.webp","source_updated_at":"2026-11-04T10:00:00Z"}"""
    )

    @Test
    fun `contenu public lu avec tolérance`() {
        val c = publicContent(content, fallbackTitle = "Crêpes")
        assertEquals("Crêpes de Mamie", c.title)
        assertEquals(2, c.ingredients.size, "ingrédient sans nom ignoré")
        assertEquals(250.0, c.ingredients[0].quantity)
        assertEquals("pots", c.ingredients[1].unit)
        assertEquals(listOf("Mélanger.", "Cuire.", "Servir."), c.steps.map { it.text })
        assertEquals(120, c.steps[1].timerSeconds)
        assertEquals("v/a_thumb.webp", c.thumbPath)
        assertEquals("Recette", publicContent(null, fallbackTitle = "Recette").title)
    }

    @Test
    fun `copie privée - FORKED, attribution, unités et nouveaux ids`() {
        val recipeId = UUID.randomUUID()
        val owner = UUID.randomUUID()
        val recipe = CommunityCopies.toPrivateRecipe(
            SavedCopy(publicContent(content, "Crêpes"), imagePath = "v/a.webp", authorPseudo = "marie"),
            recipeId,
            owner,
            Instant.parse("2026-11-04T12:00:00Z")
        )
        assertEquals(Origin.FORKED, recipe.origin)
        assertEquals(recipeId, recipe.id)
        assertEquals(owner, recipe.ownerId)
        assertEquals("D’après @marie · marmiton.org", recipe.sourceName)
        assertEquals("https://www.marmiton.org/crepes", recipe.sourceUrl)
        assertEquals(Difficulty.EASY, recipe.difficulty)
        assertEquals(setOf(DietFlag.VEGETARIAN), recipe.dietFlags)
        assertEquals(UnitCode.G, recipe.ingredients[0].unit)
        assertNull(recipe.ingredients[0].customUnit)
        assertNull(recipe.ingredients[1].unit)
        assertEquals("pots", recipe.ingredients[1].customUnit)
        assertEquals(listOf(0, 1), recipe.ingredients.map { it.position })
        assertNull(recipe.imagePath, "photo copiée à part dans le bucket privé")
        assertTrue(recipe.ingredients.map { it.id }.toSet().size == 2)
        assertEquals("D’après la communauté", CommunityCopies.attribution(null, null))
    }

    @Test
    fun `catégories et Découvrir regroupés dans l'ordre reçu`() {
        val rows = COMMUNITY_JSON.decodeFromString(
            ListSerializer(CardDto.serializer()),
            """[${card(
                "desserts",
                "Desserts",
                "dessert",
                null,
                "a"
            )},${card("desserts", "Desserts", "dessert", null, "b")},
                ${card("plats", "Plats", "plat", null, "c")}]"""
        )
        val categories = categoryRows(rows)
        assertEquals(listOf("desserts", "plats"), categories.map { it.key })
        assertEquals(listOf("a", "b"), categories[0].cards.map { it.title })
        assertEquals("dessert", categories[0].tag)

        val feed = discoverFeed(
            COMMUNITY_JSON.decodeFromString(
                ListSerializer(CardDto.serializer()),
                """[${card(null, null, null, "for_you", "x")},${card(null, null, null, "new", "y")}]"""
            )
        )
        assertEquals(listOf("x"), feed.forYou.map { it.title })
        assertEquals(listOf("y"), feed.newest.map { it.title })
        assertTrue(feed.popularToday.isEmpty() && feed.popularWeek.isEmpty())
    }

    private fun card(key: String?, label: String?, tag: String?, section: String?, title: String): String {
        val extra = listOfNotNull(
            key?.let { "\"category_key\":\"$it\"" },
            label?.let { "\"category_label\":\"$it\"" },
            tag?.let { "\"category_tag\":\"$it\"" },
            section?.let { "\"section\":\"$it\"" }
        ).joinToString(",")
        return """{"family_id":"${UUID.randomUUID()}","family_title":"F","variant_count":2,
                   "variant_id":"${UUID.randomUUID()}","title":"$title","verified":true,"rating_count":0,
                   "tags":["dessert"],"rank":0.5,$extra}"""
    }
}
