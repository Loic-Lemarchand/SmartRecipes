package com.smartrecipes.shared.data.sync

/**
 * Propriétaire d'une écriture en attente, lu dans son JSON (`"owner_id":"…"`), comme le fait
 * [LocalDataWiper.purgeForeign]. Null : écriture sans propriétaire (jamais effacée par le nettoyage).
 */
object PendingOwner {
    private val OWNER = Regex("\"owner_id\"\\s*:\\s*\"([^\"]+)\"")

    fun of(payload: String): String? = OWNER.find(payload)?.groupValues?.get(1)
}
