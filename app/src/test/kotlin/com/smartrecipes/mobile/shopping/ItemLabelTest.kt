package com.smartrecipes.mobile.shopping

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitCode
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ItemLabelTest {

    private fun item(name: String, quantity: Double? = null, unit: UnitCode? = null) = ShoppingItem(
        id = UUID.randomUUID(), listId = UUID.randomUUID(), ownerId = UUID.randomUUID(), name = name,
        normalizedName = name, quantity = quantity, unit = unit, aisle = Aisle.OTHER, isChecked = false,
        isManual = true, inPantry = false, note = null, sourceRecipeIds = emptyList(),
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `la quantite enregistree est affichee telle quelle`() {
        val label = itemLabel(item("citrons", quantity = 2.0))
        assertEquals("citrons", label.name)
        assertTrue(label.quantity.startsWith("2"), label.quantity)
    }

    @Test
    fun `une unite hors catalogue en tete du nom est mise en evidence`() {
        val label = itemLabel(item("2 pots de yaourt"))
        assertEquals("yaourt", label.name)
        assertTrue(label.quantity.startsWith("2 pot"), label.quantity)
    }

    @Test
    fun `une quantite en fin de saisie est mise en evidence`() {
        val label = itemLabel(item("lait 2 L"))
        assertEquals("lait", label.name)
        assertTrue(label.quantity.startsWith("2"), label.quantity)
    }

    @Test
    fun `un nombre qui complete le nom n est pas une quantite`() {
        val label = itemLabel(item("Pack de 6"))
        assertEquals("Pack de 6", label.name)
        assertEquals("", label.quantity)
    }

    @Test
    fun `un nom sans quantite reste sans pastille`() {
        val label = itemLabel(item("sel"))
        assertEquals("sel", label.name)
        assertEquals("", label.quantity)
    }
}
