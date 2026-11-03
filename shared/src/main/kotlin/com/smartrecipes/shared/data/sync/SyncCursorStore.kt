package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.SyncCursorDao
import com.smartrecipes.shared.data.local.entity.SyncCursorEntity

/** Curseur de pull incrémental (design §7.4) : `synced_at` serveur + id de départage. */
data class SyncCursor(
    val syncedAtMillis: Long,
    val id: String,
    val lastFullSyncAtMillis: Long?,
) {
    companion object {
        const val NIL_UUID = "00000000-0000-0000-0000-000000000000"
        fun initial(): SyncCursor = SyncCursor(0L, NIL_UUID, null)
    }
}

/** Persistance des curseurs par table (design §7.1). */
class SyncCursorStore(private val dao: SyncCursorDao) {

    suspend fun get(table: String): SyncCursor {
        val e = dao.find(table) ?: return SyncCursor.initial()
        return SyncCursor(e.cursorSyncedAt, e.cursorId, e.lastFullSyncAt)
    }

    suspend fun set(table: String, cursor: SyncCursor) {
        dao.upsert(
            SyncCursorEntity(
                tableName = table,
                cursorSyncedAt = cursor.syncedAtMillis,
                cursorId = cursor.id,
                lastFullSyncAt = cursor.lastFullSyncAtMillis,
            ),
        )
    }

    suspend fun clear() = dao.clear()
}
