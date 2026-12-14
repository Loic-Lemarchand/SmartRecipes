package com.smartrecipes.shared.data.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Ligne distante minimale pour le curseur et la fusion (design §7.4). */
data class RemoteRow(
    val id: String,
    val syncedAtMillis: Long,
    val updatedAtMillis: Long,
    val deleted: Boolean
)

/**
 * Passerelle distante : lit une page de lignes d'une table triée par (synced_at, id), à partir du
 * curseur. Implémentée en data par PostgREST ; abstraite pour les tests.
 */
interface RemoteGateway {
    /**
     * @return jusqu'à [limit] lignes où `synced_at > fromSyncedAt` OU
     *   (`synced_at = fromSyncedAt` ET `id > fromId`), triées par (synced_at, id).
     */
    suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int): List<RemoteRow>
}

/**
 * Applique localement la décision du [Merger] pour une ligne distante (upsert/suppression),
 * et expose l'`updated_at` de l'écriture en attente éventuelle. Implémenté en data (Room).
 */
interface MergeApplier {
    /** `updated_at` de l'écriture en attente sur (table,id), ou null. */
    suspend fun pendingUpdatedAt(table: String, id: String): Long?

    /** Applique un upsert distant de la ligne (data source distante → Room) et supprime le pending. */
    suspend fun applyUpsert(table: String, id: String)

    /** Applique une suppression distante (physique) et supprime le pending. */
    suspend fun applyDelete(table: String, id: String)
}

/** Pousse la file d'écritures (implémenté par PushWorker/runner). */
fun interface Pusher {
    suspend fun push()
}

/**
 * Moteur de synchronisation (design §7.4). Pull incrémental paginé (500), curseur `synced_at` avec
 * recouvrement de 2 min, un seul sync à la fois (Mutex), ordonnancement push puis pull.
 */
class SyncEngine(
    private val gateway: RemoteGateway,
    private val applier: MergeApplier,
    private val cursors: SyncCursorStore,
    private val pusher: Pusher,
    private val tables: List<String> = SyncTable.pullOrder,
    private val pageSize: Int = PAGE_SIZE,
    /** Appelé après chaque table tirée (S28 : arrivée dans une famille, départ). */
    private val afterTable: suspend (String) -> Unit = {}
) {
    private val mutex = Mutex()

    /** Sync complet : push puis pull, protégé par un Mutex (un seul à la fois, Ex. 6.3). */
    suspend fun sync() = mutex.withLock {
        pusher.push()
        for (table in tables) {
            pullTable(table)
            afterTable(table)
        }
    }

    /**
     * Pull seul, dans l'ordre parent → enfant (le push est fait par l'appelant) : toutes les tables, ou
     * seulement celles de [only] (mise à jour en direct de la famille, N10).
     */
    suspend fun pull(only: Collection<String>? = null) = mutex.withLock {
        for (table in tables) {
            if (only != null && table !in only) continue
            pullTable(table)
            afterTable(table)
        }
    }

    /** Pull paginé d'une table, avançant le curseur à chaque page (transaction côté applier). */
    suspend fun pullTable(table: String) {
        val stored = cursors.get(table)
        // Fenêtre de recouvrement de 2 min (transactions validées en retard).
        val fromSyncedAt = (stored.syncedAtMillis - OVERLAP_MILLIS).coerceAtLeast(0L)
        var cursorSyncedAt = fromSyncedAt
        var cursorId = if (fromSyncedAt == stored.syncedAtMillis) stored.id else SyncCursor.NIL_UUID

        while (true) {
            val page = gateway.pullPage(table, cursorSyncedAt, cursorId, pageSize)
            if (page.isEmpty()) break

            for (row in page) {
                val pending = applier.pendingUpdatedAt(table, row.id)
                when (Merger.decide(row.updatedAtMillis, row.deleted, pending)) {
                    Merger.Decision.ApplyRemoteUpsert -> applier.applyUpsert(table, row.id)
                    Merger.Decision.ApplyRemoteDelete -> applier.applyDelete(table, row.id)
                    Merger.Decision.KeepLocal -> Unit
                }
            }
            val last = page.last()
            cursorSyncedAt = last.syncedAtMillis
            cursorId = last.id
            cursors.set(table, stored.copy(syncedAtMillis = cursorSyncedAt, id = cursorId))

            if (page.size < pageSize) break
        }
    }

    companion object {
        const val PAGE_SIZE = 500
        const val OVERLAP_MILLIS = 2 * 60 * 1000L // 2 minutes
    }
}
