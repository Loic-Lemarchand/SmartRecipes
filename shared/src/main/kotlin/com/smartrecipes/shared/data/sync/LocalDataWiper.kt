package com.smartrecipes.shared.data.sync

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartrecipes.shared.data.auth.SessionBlobStore
import com.smartrecipes.shared.data.local.SmartRecipesDatabase

/**
 * Efface les données locales à la déconnexion / révocation / suppression de compte (design §7.9).
 * `clearAllTables()` vide Room ; les curseurs et la session chiffrée sont effacés. L'`InstallationId`
 * n'est JAMAIS effacé ici (DataStore dédié) : la montre doit retrouver sa ligne device_sessions.
 */
class LocalDataWiper(
    private val database: SmartRecipesDatabase,
    private val cursors: SyncCursorStore,
    private val sessionStore: SessionBlobStore
) : Wiper {
    override suspend fun wipe() {
        database.clearAllTables()
        cursors.clear()
        sessionStore.clear()
        // InstallationId : conservé volontairement (§7.9).
    }

    /**
     * Données seules, session gardée : après la fusion d'un invité dans un compte, la copie locale
     * (encore au nom de l'invité) est vidée puis retirée entière du serveur.
     */
    suspend fun wipeData() {
        database.clearAllTables()
        cursors.clear()
    }

    /** Curseurs seuls : le prochain pull relit TOUT le compte (données locales gardées). */
    suspend fun forgetCursors() = cursors.clear()

    /**
     * Garde-fou (2026-11-08, « à la déconnexion, les recettes du compte doivent disparaître ») : le
     * téléphone ne garde QUE les données de [ownerId]. Toute ligne d'un autre propriétaire (compte
     * quitté, ancien invité, session expirée…) est effacée de la copie locale — jamais du serveur —
     * avec ses écritures en attente ; les curseurs sont alors oubliés pour relire tout le compte.
     * Exception (S28) : la liste et le planning de SA famille, écrits aussi par les autres membres.
     * @return nombre de lignes effacées.
     */
    suspend fun purgeForeign(ownerId: String): Int = database.withTransaction {
        val db = database.openHelper.writableDatabase
        val me = arrayOf(ownerId)
        var removed = OWNED_TABLES.sumOf { table -> db.delete(table, "owner_id != ?", me) }
        removed += FAMILY_TABLES.sumOf { table ->
            db.delete(table, "owner_id != ? AND (household_id IS NULL OR household_id NOT IN ($MY_FAMILY))", me + me)
        }
        removed += db.delete(
            "shopping_items",
            "owner_id != ? AND list_id NOT IN (SELECT id FROM shopping_lists WHERE household_id IN ($MY_FAMILY))",
            me + me
        )
        removed += db.delete("household_members", "household_id NOT IN ($MY_CIRCLES)", me)
        removed += db.delete("households", "id NOT IN ($MY_CIRCLES)", me)
        // Photos en attente d'envoi pour le dossier d'un autre (`{owner}/…`) : le stockage les refuserait.
        removed += db.delete("pending_uploads", "storage_path NOT LIKE ?", arrayOf("$ownerId/%"))
        if (removed > 0) {
            // Changement de compte : les imports en cours et minuteurs de l'ancien ne le suivent pas
            // (un import enregistrerait sa recette chez le nouvel utilisateur).
            db.execSQL("DELETE FROM import_jobs")
            db.execSQL("DELETE FROM timers")
            // Index de recherche des recettes effacées.
            db.execSQL(
                "DELETE FROM recipes_fts WHERE rowid IN " +
                    "(SELECT rowid FROM recipe_fts_map WHERE recipe_id NOT IN (SELECT id FROM recipes))"
            )
            db.execSQL("DELETE FROM recipe_fts_map WHERE recipe_id NOT IN (SELECT id FROM recipes)")
        }
        // Écritures en attente au nom d'un autre : le serveur les refuserait (et elles fuiraient).
        // Le compte noté à l'écriture fait foi (un article de la famille porte l'owner_id d'un autre).
        removed += db.delete(
            "pending_writes",
            "(account_id IS NOT NULL AND account_id != ?) OR " +
                "(account_id IS NULL AND payload LIKE ? AND payload NOT LIKE ?)",
            arrayOf(ownerId, "%\"owner_id\":\"%", "%\"owner_id\":\"$ownerId\"%")
        )
        if (removed > 0) cursors.clear()
        removed
    }

    /**
     * Départ d'une famille (S28) : sa liste et son planning ne sont plus lisibles, le serveur ne les
     * renverra jamais supprimés ; la copie locale les efface, avec leurs écritures en attente.
     * @return nombre de lignes effacées.
     */
    suspend fun purgeDepartedFamilies(userId: String): Int = database.withTransaction {
        val db = database.openHelper.writableDatabase
        val me = arrayOf(userId)
        val gone = "household_id IS NOT NULL AND household_id NOT IN ($MY_FAMILY)"
        val goneItems = "list_id IN (SELECT id FROM shopping_lists WHERE $gone)"
        var removed = dropPending(db, "shopping_items", goneItems, me)
        removed += db.delete("shopping_items", goneItems, me)
        removed += FAMILY_TABLES.sumOf { table ->
            dropPending(db, table, gone, me) + db.delete(table, gone, me)
        }
        removed
    }

    /** Écritures en attente des lignes de [table] qui vérifient [where]. */
    private fun dropPending(db: SupportSQLiteDatabase, table: String, where: String, args: Array<String>): Int =
        db.delete(
            "pending_writes",
            "table_name = ? AND row_id IN (SELECT id FROM $table WHERE $where)",
            arrayOf(table) + args
        )

    companion object {
        /** Tables locales portant `owner_id` (données d'un compte, jamais partagées). */
        val OWNED_TABLES = listOf(
            "recipes", "ingredients", "steps", "collections", "collection_recipes", "cook_events",
            "user_recipe_state", "user_preferences", "device_sessions"
        )

        /** Tables partageables avec sa famille (S28), par `household_id`. */
        val FAMILY_TABLES = listOf("shopping_lists", "meal_plan_entries", "meal_plan_weeks")

        private const val MY_FAMILY =
            "SELECT household_id FROM household_members WHERE user_id = ? AND kind = 'FAMILY' AND deleted_at IS NULL"
        private const val MY_CIRCLES = "SELECT household_id FROM household_members WHERE user_id = ?"
    }
}
