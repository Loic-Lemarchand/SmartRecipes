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
    fun `ordre de mon magasin - rayons dans l ordre choisi, rayons oublies a la fin`() {
        val items = listOf(item("lait", Aisle.DAIRY), item("tomate", Aisle.PRODUCE), item("riz", Aisle.GROCERY))
        val (sections, _) = groupByAisle(items, listOf(Aisle.GROCERY, Aisle.DAIRY))
        assertEquals(listOf(Aisle.GROCERY, Aisle.DAIRY, Aisle.PRODUCE), sections.map { it.aisle })
    }

    @Test
    fun `deplacer un rayon d une place, sans sortir de la liste`() {
        val order = Aisle.entries.toList()
        assertEquals(Aisle.DAIRY, AisleOrder.move(order, Aisle.DAIRY, -1)[1])
        assertEquals(order, AisleOrder.move(order, Aisle.PRODUCE, -1))
        assertEquals(order, AisleOrder.move(order, Aisle.OTHER, 1))
        assertEquals(Aisle.entries.toList(), AisleOrder.complete(listOf(Aisle.PRODUCE, Aisle.PRODUCE)))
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
        Aisle.entries.forEach { assert(it.label != 0) }
    }
}
