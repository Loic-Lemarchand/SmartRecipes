package com.smartrecipes.shared.data.sync

import androidx.room.withTransaction
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.domain.time.TrustedClock

/**
 * Point d'entrée unique des écritures locales (design §7.2). Chaque écriture ouvre UNE transaction
 * Room qui :
 * 1. applique la modification des entités (via [block]) ;
 * 2. pose `updated_at = TrustedClock.now()` (fourni au bloc) ;
 * 3. insère ou fusionne la ligne `pending_writes` (via [PendingWriteQueue]).
 *
 * L'affichage est mis à jour immédiatement par les `Flow` Room. Une op non conforme au registre
 * [SyncTable] lève `IllegalArgumentException` avant toute modification.
 */
class LocalWriter(
    private val database: SmartRecipesDatabase,
    private val queue: PendingWriteQueue,
    private val clock: TrustedClock,
) {

    /** Contexte fourni au bloc d'écriture : l'horodatage de confiance et l'enfilement. */
    class WriteScope internal constructor(
        val updatedAt: Long,
        private val queue: PendingWriteQueue,
    ) {
        /** Enregistre une écriture en attente pour la ligne modifiée. */
        suspend fun enqueue(table: String, rowId: String, op: WriteOp, payload: String) {
            queue.enqueue(table, rowId, op, payload, updatedAt)
        }
    }

    /**
     * Exécute [block] dans une transaction Room. L'`updated_at` de confiance est calculé une fois
     * et partagé par l'entité et la ligne `pending_writes`, garantissant un LWW cohérent.
     */
    suspend fun <T> write(block: suspend WriteScope.() -> T): T {
        val updatedAt = clock.nowMillis()
        return database.withTransaction {
            val scope = WriteScope(updatedAt, queue)
            scope.block()
        }
    }
}
