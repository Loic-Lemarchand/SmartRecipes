package com.smartrecipes.mobile.library

import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.suggestion.CookAgain
import com.smartrecipes.shared.domain.suggestion.SuggestionPick
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** « Ce soir ? » : choix de l'IA gardé pour la journée, sinon les règles (mêmes cas que le site). */
class TonightListTest {

    private val now = Instant.parse("2026-12-07T18:00:00Z")
    private val today = LocalDate.of(2026, 12, 7)
    private val library = listOf("Curry", "Dahl", "Tacos").mapIndexed { i, title -> recipe(i, title) }
    private val own = CookAgain.candidates(library, emptyList(), now, today)
    private val dishes = listOf(card("Gratin de chou-fleur", listOf("plat")))

    private fun saved(): SavedTonight {
        val picks = listOf("c0" to "De saison", "m1" to "Vite fait", "m0" to "Favori", "m9" to "?", "" to "?")
        val ideas = TonightList.ideas(picks.map { SuggestionPick(it.first, it.second) }, own, dishes)
        return SavedTonight(today.toString(), "u", "fr", now.toEpochMilli(), ideas)
    }

    private fun reasons(
        saved: SavedTonight?,
        user: String? = "u",
        day: LocalDate = today,
        library: List<Recipe> = this.library,
        pinned: List<Recipe> = emptyList()
    ) = TonightList.of(saved, user, library, emptyList(), emptySet(), now, day, pinned).map { it.reason }

    @Test
    fun `choix de l IA dans l ordre, reperes inconnus ignores`() {
        assertEquals(listOf("De saison", "Vite fait", "Favori"), reasons(saved()))
        assertEquals(3, reasons(saved(), user = null).filterNotNull().size)
    }

    @Test
    fun `autre jour, autre compte ou trop peu d idees restantes, les regles`() {
        assertTrue(reasons(saved(), day = today.plusDays(1)).all { it == null })
        assertTrue(reasons(saved(), user = "v").all { it == null })
        assertTrue(reasons(saved(), pinned = listOf(own[0].recipe)).all { it == null })
        assertTrue(reasons(saved(), library = library + recipe(9, "Gratin de chou-fleur")).all { it == null })
        assertEquals(3, reasons(null).size)
    }

    @Test
    fun `une fois par jour, un echec attend une heure`() {
        val done = saved()
        assertFalse(TonightList.needsPick(done, today, "u", "fr", now.plusSeconds(7_200)))
        assertTrue(TonightList.needsPick(done, today.plusDays(1), "u", "fr", now))
        assertTrue(TonightList.needsPick(null, today, "u", "fr", now))
        val failed = done.copy(ideas = emptyList())
        assertFalse(TonightList.needsPick(failed, today, "u", "fr", now.plusSeconds(60)))
        assertTrue(TonightList.needsPick(failed, today, "u", "fr", now.plusSeconds(3_600)))
    }

    @Test
    fun `Communaute, plats que je n ai pas deja, regimes garantis`() {
        val cards = listOf(
            card("CURRY", listOf("plat")),
            card("Spaghetti à l'ail", listOf("plat", "pâtes", "végétarien")),
            card("Cake aux olives", listOf("apéritif")),
            card("Sans type", emptyList()),
            card("Poulet rôti", listOf("plat", "poulet"))
        )
        val none = emptySet<DietFlag>()
        val titles = TonightList.community(cards, library, none, today).map { it.title }
        assertEquals(listOf("Spaghetti à l'ail", "Poulet rôti"), titles)
        val vegetarian = TonightList.community(cards, library, setOf(DietFlag.VEGETARIAN), today)
        assertEquals(listOf("Spaghetti à l'ail"), vegetarian.map { it.title })
    }

    private fun recipe(id: Int, title: String) =
        detailRecipe(tags = listOf("plat")).copy(id = UUID(7, id.toLong()), title = title)

    private fun card(title: String, tags: List<String>) = CommunityCard(
        familyId = UUID.randomUUID(), familyTitle = title, variantCount = 1, variantId = UUID.randomUUID(),
        title = title, authorPseudo = "lou", verified = true, official = false, ratingAvg = null, ratingCount = 0,
        imagePath = null, thumbPath = null, tags = tags, totalTimeMin = 40, difficulty = null
    )
}
