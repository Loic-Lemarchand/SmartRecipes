package com.smartrecipes.shared.domain.policy

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Tests des écritures autorisées sur la montre (design §3.3). */
class WatchWritePolicyTest {

    @Test
    fun `user_recipe_state en ensure_then_patch autorise`() {
        assertTrue(
            WatchWritePolicy.isAllowed(
                "user_recipe_state",
                SyncOp.ENSURE_THEN_PATCH,
                setOf("is_favorite", "updated_at"),
            ),
        )
    }

    @Test
    fun `cook_events en upsert autorise`() {
        assertTrue(WatchWritePolicy.isAllowed("cook_events", SyncOp.UPSERT, emptySet()))
    }

    @Test
    fun `shopping_items patch is_checked autorise`() {
        assertTrue(WatchWritePolicy.isAllowed("shopping_items", SyncOp.PATCH, setOf("is_checked")))
    }

    @Test
    fun `upsert sur profiles refuse`() {
        assertFalse(WatchWritePolicy.isAllowed("profiles", SyncOp.UPSERT, setOf("username")))
        assertThrows(IllegalArgumentException::class.java) {
            WatchWritePolicy.require("profiles", SyncOp.UPSERT, setOf("username"))
        }
    }

    @Test
    fun `colonne interdite sur user_recipe_state refuse`() {
        assertFalse(
            WatchWritePolicy.isAllowed(
                "user_recipe_state",
                SyncOp.ENSURE_THEN_PATCH,
                setOf("personal_notes"),
            ),
        )
    }

    @Test
    fun `patch sur recipes refuse`() {
        assertThrows(IllegalArgumentException::class.java) {
            WatchWritePolicy.require("recipes", SyncOp.PATCH, setOf("title"))
        }
    }
}
