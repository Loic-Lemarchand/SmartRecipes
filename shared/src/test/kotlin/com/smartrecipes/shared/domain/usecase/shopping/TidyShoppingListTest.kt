package com.smartrecipes.shared.domain.usecase.shopping

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.shopping.TidyGroup
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Application d'un rangement IA à la liste (design §11.6). */
class TidyShoppingListTest {

    private val list = UUID.randomUUID()
    private val owner = UUID.randomUUID()

    private fun item(name: String, quantity: Double?, unit: UnitCode?, recipe: UUID = UUID.randomUUID()) = ShoppingItem(
        id = UUID.randomUUID(), listId = list, ownerId = owner, name = name, normalizedName = name,
        quantity = quantity, unit = unit, aisle = Aisle.OTHER, isChecked = false, isManual = false,
        inPantry = false, note = null, sourceRecipeIds = listOf(recipe),
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `un groupe garde le premier article, met a jour son nom et supprime les autres`() {
        val g1 = item("gingembre (pelé et émincé)", 14.0, UnitCode.G)
        val g2 = item("gingembre frais (pelé et finement râpé)", 14.0, UnitCode.G)
        val ail = item("d'ail écrasées et grossièrement haché", 4.0, UnitCode.CLOVE)
        val groups = listOf(
            TidyGroup(listOf(g1.id, g2.id), "Gingembre frais", 28.0, UnitCode.G, Aisle.PRODUCE, null),
            TidyGroup(listOf(ail.id), "Ail", 4.0, UnitCode.CLOVE, Aisle.PRODUCE, null)
        )
        val now = Instant.parse("2026-11-04T10:00:00Z")

        val (toSave, toDelete) = TidyShoppingList.apply(listOf(g1, g2, ail), groups, now)

        assertEquals(listOf(g2.id), toDelete)
        val ginger = toSave.single { it.id == g1.id }
        assertEquals("Gingembre frais", ginger.name)
        assertEquals("gingembre frai", ginger.normalizedName.take(14))
        assertEquals(28.0, ginger.quantity!!, 1e-9)
        assertEquals(Aisle.PRODUCE, ginger.aisle)
        assertEquals(g1.sourceRecipeIds + g2.sourceRecipeIds, ginger.sourceRecipeIds, "recettes d'origine fusionnées")
        assertEquals(now, ginger.updatedAt)
        assertEquals("Ail", toSave.single { it.id == ail.id }.name)
    }

    @Test
    fun `un article deja propre n est pas reecrit`() {
        val clean = item("Lait", 500.0, UnitCode.ML).copy(aisle = Aisle.DAIRY, normalizedName = "lait")
        val (toSave, toDelete) = TidyShoppingList.apply(
            listOf(clean),
            listOf(TidyGroup(listOf(clean.id), "Lait", 500.0, UnitCode.ML, Aisle.DAIRY, null)),
            Instant.now()
        )
        assertTrue(toSave.isEmpty())
        assertTrue(toDelete.isEmpty())
    }

    @Test
    fun `un id inconnu est ignore`() {
        val a = item("Sel", null, null)
        val (toSave, toDelete) = TidyShoppingList.apply(
            listOf(a),
            listOf(TidyGroup(listOf(UUID.randomUUID()), "Fantôme", 1.0, null, Aisle.OTHER, null)),
            Instant.now()
        )
        assertTrue(toSave.isEmpty() && toDelete.isEmpty())
    }
}
