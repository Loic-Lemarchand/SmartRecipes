package com.smartrecipes.mobile.community

import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choix des rubriques de l'accueil de la Communauté (à la une, thème de la semaine). */
class CommunityHomeTest {

    private fun card(title: String, photo: Boolean = false, family: UUID = UUID.randomUUID()) = CommunityCard(
        familyId = family,
        familyTitle = title,
        variantCount = 1,
        variantId = UUID.randomUUID(),
        title = title,
        authorPseudo = "lea",
        verified = true,
        official = false,
        ratingAvg = null,
        ratingCount = 0,
        imagePath = if (photo) "p/$title.jpg" else null,
        thumbPath = null,
        tags = emptyList(),
        totalTimeMin = null,
        difficulty = null
    )

    @Test
    fun `a la une sans doublon et photos en premier`() {
        val shared = UUID.randomUUID()
        val a = card("A", family = shared)
        val b = card("B", photo = true)
        val featured = featuredCards(listOf(listOf(a, b), listOf(card("A bis", family = shared))))
        assertEquals(listOf("B", "A"), featured.map { it.title })
    }

    @Test
    fun `a la une limitee a cinq`() {
        val many = (1..9).map { card("R$it") }
        assertEquals(5, featuredCards(listOf(many)).size)
    }

    @Test
    fun `theme de la semaine stable dans la semaine et parmi les categories fournies`() {
        val rows = listOf(
            CategoryRow("pates", "Pâtes", "pâtes", listOf(card("1"), card("2"))),
            CategoryRow("riz", "Riz", "riz", listOf(card("3"))),
            CategoryRow("dessert", "Desserts", "dessert", listOf(card("4"), card("5"), card("6")))
        )
        val monday = LocalDate.of(2026, 12, 21)
        val theme = weeklyTheme(rows, monday)
        assertEquals(theme, weeklyTheme(rows, monday.plusDays(6)))
        assertTrue(theme!!.key != "riz")
    }

    @Test
    fun `pas de theme sans categorie fournie`() {
        assertNull(weeklyTheme(listOf(CategoryRow("riz", "Riz", "riz", listOf(card("1"))))))
    }
}
