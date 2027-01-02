package com.smartrecipes.mobile.community

import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.planning.WeekIdeas
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.suggestion.SuggestionPick
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Choix de l'IA dans la Communauté et pour la semaine du planning (mêmes cas que le site). */
class CommunityPickerTest {

    private val now = Instant.parse("2027-01-11T10:00:00Z")
    private val monday = LocalDate.of(2027, 1, 11)
    private val library = listOf(detailRecipe().copy(title = "Dahl"))
    private val cards = listOf(
        card("Dahl", listOf("plat", "végétarien")),
        card("Brownie", listOf("dessert", "végétarien")),
        card("Chapon de Noël", listOf("plat", "poulet")),
        card("Gaspacho", listOf("soupe", "été")),
        card("Gratin", listOf("plat", "végétarien")),
        card("gratin", listOf("plat"))
    )

    @Test
    fun `de saison, sans fete, une fois chaque plat, les miens a la fin`() {
        val titles = CommunityPicker.candidates(cards, library, emptySet(), monday).map { it.title }
        assertEquals(listOf("Brownie", "Gratin", "Dahl"), titles)
        val noel = CommunityPicker.candidates(cards, library, emptySet(), LocalDate.of(2026, 12, 21))
        assertTrue(noel.any { it.title == "Chapon de Noël" })
        val vegan = CommunityPicker.candidates(cards, library, setOf(DietFlag.VEGAN), monday)
        assertTrue(vegan.isEmpty())
    }

    @Test
    fun `deux rangees, jamais un dessert pour les diners de la semaine`() {
        val candidates = CommunityPicker.candidates(cards, library, emptySet(), monday)
        val request = CommunityPicker.request(candidates, library, listOf("Dahl"), emptyList(), monday)
        assertEquals(listOf(false, false, true), request.candidates.map { it.owned })
        val picks = listOf(
            SuggestionPick("c0", "Gourmand", "you"),
            SuggestionPick("c0", "Dessert", "week"),
            SuggestionPick("c1", "Réconfortant", "week"),
            SuggestionPick("c9", "?", "week")
        )
        val forYou = CommunityPicker.row(picks, SuggestionPick.SLOT_YOU, candidates, monday)
        val week = CommunityPicker.row(picks, SuggestionPick.SLOT_WEEK, candidates, monday)
        val saved = SavedCommunityPicks(monday.toString(), "u", "fr", now.toEpochMilli(), forYou, week)
        val shown = CommunityPicker.show(saved, cards)
        assertEquals(listOf("Brownie" to "Gourmand"), shown.forYou.map { it.card.title to it.reason })
        assertEquals(listOf("Gratin" to "Réconfortant"), shown.thisWeek.map { it.card.title to it.reason })
        assertTrue(CommunityPicker.show(saved, emptyList()).forYou.isEmpty())
    }

    @Test
    fun `une fois par semaine, un echec attend une heure`() {
        val pick = listOf(SavedCommunityPick("v", "r"))
        val done = SavedCommunityPicks(monday.toString(), "u", "fr", now.toEpochMilli(), pick, emptyList())
        assertFalse(CommunityPicker.needsPick(done, monday, "u", "fr", now.plusSeconds(90_000)))
        assertTrue(CommunityPicker.needsPick(done, monday.plusWeeks(1), "u", "fr", now))
        assertTrue(CommunityPicker.needsPick(done, monday, "v", "fr", now))
        val failed = done.copy(forYou = emptyList())
        assertFalse(CommunityPicker.needsPick(failed, monday, "u", "fr", now.plusSeconds(60)))
        assertTrue(CommunityPicker.needsPick(failed, monday, "u", "fr", now.plusSeconds(3_600)))
    }

    @Test
    fun `planning, un choix par jour demande`() {
        val recipes = listOf("A", "B").map { detailRecipe().copy(id = UUID.randomUUID(), title = it) }
        val picks = listOf(
            SuggestionPick("m1", "", monday.toString()),
            SuggestionPick("m0", "", "2027-02-01"),
            SuggestionPick("x", "", monday.plusDays(1).toString())
        )
        val chosen = WeekIdeas.chosen(picks, recipes, listOf(monday, monday.plusDays(1)))
        assertEquals(mapOf(monday to recipes[1].id), chosen)
    }
}

internal fun card(title: String, tags: List<String>) = CommunityCard(
    familyId = UUID.randomUUID(), familyTitle = title, variantCount = 1, variantId = UUID.randomUUID(),
    title = title, authorPseudo = "lou", verified = true, official = false, ratingAvg = null, ratingCount = 0,
    imagePath = null, thumbPath = null, tags = tags, totalTimeMin = 40, difficulty = null
)
