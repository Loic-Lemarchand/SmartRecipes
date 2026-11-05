package com.smartrecipes.mobile.shopping

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ShoppingGroupingTest {

    private fun item(name: String, aisle: Aisle, checked: Boolean = false) = ShoppingItem(
        id = UUID.randomUUID(), listId = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name,
        normalizedName = name, quantity = null, unit = null, aisle = aisle, isChecked = checked,
        isManual = true, inPantry = false, note = null, sourceRecipeIds = emptyList(),
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `rayons dans l ordre du parcours, articles par nom`() {
        val (sections, checked) = groupByAisle(
            listOf(
                item("lait", Aisle.DAIRY),
                item("tomate", Aisle.PRODUCE),
                item("Ail", Aisle.PRODUCE),
                item("riz", Aisle.GROCERY)
            )
        )
        assertEquals(listOf(Aisle.PRODUCE, Aisle.DAIRY, Aisle.GROCERY), sections.map { it.aisle })
        assertEquals(listOf("Ail", "tomate"), sections.first().items.map { it.name })
        assertEquals(0, checked.size)
    }

    @Test
    fun `les articles coches sortent de leur rayon`() {
        val (sections, checked) = groupByAisle(
            listOf(item("lait", Aisle.DAIRY, checked = true), item("beurre", Aisle.DAIRY))
        )
        assertEquals(listOf("beurre"), sections.single().items.map { it.name })
        assertEquals(listOf("lait"), checked.map { it.name })
    }

    @Test
    fun `chaque rayon a un libelle`() {
        Aisle.entries.forEach { assert(it.label.isNotBlank()) }
    }
}
