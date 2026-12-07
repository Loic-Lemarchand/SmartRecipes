package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.entity.WriteOp
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Vérifie le registre des opérations autorisées par table (design §7.2). */
class SyncTableTest {

    @Test
    fun `profiles n'accepte que PATCH`() {
        assertDoesNotThrow { SyncTable.requireAllowed(SyncTable.PROFILES, WriteOp.PATCH) }
        assertThrows(IllegalArgumentException::class.java) {
            SyncTable.requireAllowed(SyncTable.PROFILES, WriteOp.UPSERT)
        }
    }

    @Test
    fun `user_recipe_state n'accepte que ENSURE_THEN_PATCH`() {
        assertDoesNotThrow {
            SyncTable.requireAllowed(SyncTable.USER_RECIPE_STATE, WriteOp.ENSURE_THEN_PATCH)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SyncTable.requireAllowed(SyncTable.USER_RECIPE_STATE, WriteOp.UPSERT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SyncTable.requireAllowed(SyncTable.USER_RECIPE_STATE, WriteOp.PATCH)
        }
    }

    @Test
    fun `shopping_items accepte UPSERT et PATCH`() {
        assertDoesNotThrow { SyncTable.requireAllowed(SyncTable.SHOPPING_ITEMS, WriteOp.UPSERT) }
        assertDoesNotThrow { SyncTable.requireAllowed(SyncTable.SHOPPING_ITEMS, WriteOp.PATCH) }
    }

    @Test
    fun `shopping_lists accepte UPSERT et PATCH, pour supprimer une liste en double`() {
        assertDoesNotThrow { SyncTable.requireAllowed(SyncTable.SHOPPING_LISTS, WriteOp.UPSERT) }
        assertDoesNotThrow { SyncTable.requireAllowed(SyncTable.SHOPPING_LISTS, WriteOp.PATCH) }
    }

    @Test
    fun `recipes n'accepte que UPSERT`() {
        assertDoesNotThrow { SyncTable.requireAllowed(SyncTable.RECIPES, WriteOp.UPSERT) }
        assertThrows(IllegalArgumentException::class.java) {
            SyncTable.requireAllowed(SyncTable.RECIPES, WriteOp.PATCH)
        }
    }

    @Test
    fun `device_sessions est hors file`() {
        assertFalse(SyncTable.isQueueable(SyncTable.DEVICE_SESSIONS))
        assertThrows(IllegalArgumentException::class.java) {
            SyncTable.requireAllowed(SyncTable.DEVICE_SESSIONS, WriteOp.UPSERT)
        }
    }

    @Test
    fun `l'ordre de pull va du parent vers l'enfant`() {
        val order = SyncTable.pullOrder
        assertTrue(order.indexOf(SyncTable.RECIPES) < order.indexOf(SyncTable.INGREDIENTS))
        assertTrue(order.indexOf(SyncTable.RECIPES) < order.indexOf(SyncTable.STEPS))
        assertTrue(order.indexOf(SyncTable.COLLECTIONS) < order.indexOf(SyncTable.COLLECTION_RECIPES))
        assertTrue(order.indexOf(SyncTable.SHOPPING_LISTS) < order.indexOf(SyncTable.SHOPPING_ITEMS))
    }
}
