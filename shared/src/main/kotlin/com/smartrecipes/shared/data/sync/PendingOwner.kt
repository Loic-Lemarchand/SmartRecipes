package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.entity.PendingWriteEntity

/**
 * Compte auquel appartient une écriture en attente : celui noté à l'écriture (`account_id`, S28),
 * sinon le propriétaire lu dans son JSON (`"owner_id":"…"`, écritures d'avant la version 4), comme le
 * fait [LocalDataWiper.purgeForeign]. Null : écriture sans propriétaire (jamais effacée par le nettoyage).
 */
object PendingOwner {
    private val OWNER = Regex("\"owner_id\"\\s*:\\s*\"([^\"]+)\"")

    fun of(payload: String): String? = OWNER.find(payload)?.groupValues?.get(1)

    fun of(write: PendingWriteEntity): String? = write.accountId ?: of(write.payload)
}
