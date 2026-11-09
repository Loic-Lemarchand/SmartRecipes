package com.smartrecipes.shared.data.sync

import androidx.room.withTransaction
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
     * @return nombre de lignes effacées.
     */
    suspend fun purgeForeign(ownerId: String): Int = database.withTransaction {
        val db = database.openHelper.writableDatabase
        var removed = OWNED_TABLES.sumOf { table -> db.delete(table, "owner_id != ?", arrayOf(ownerId)) }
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
        removed += db.delete(
            "pending_writes",
            "payload LIKE ? AND payload NOT LIKE ?",
            arrayOf("%\"owner_id\":\"%", "%\"owner_id\":\"$ownerId\"%")
        )
        if (removed > 0) cursors.clear()
        removed
    }

    companion object {
        /** Tables locales portant `owner_id` (données d'un compte). */
        val OWNED_TABLES = listOf(
            "recipes", "ingredients", "steps", "collections", "collection_recipes", "shopping_lists",
            "shopping_items", "cook_events", "user_recipe_state", "user_preferences", "device_sessions"
        )
    }
}
