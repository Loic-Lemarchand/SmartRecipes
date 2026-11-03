package com.smartrecipes.shared.data.sync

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
    private val sessionStore: SessionBlobStore,
) : Wiper {
    override suspend fun wipe() {
        database.clearAllTables()
        cursors.clear()
        sessionStore.clear()
        // InstallationId : conservé volontairement (§7.9).
    }
}
