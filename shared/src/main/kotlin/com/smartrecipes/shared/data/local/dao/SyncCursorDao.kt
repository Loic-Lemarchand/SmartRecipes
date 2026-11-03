package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartrecipes.shared.data.local.entity.SyncCursorEntity

/** Accès aux curseurs de synchronisation incrémentale par table (design §7.1, §7.4). */
@Dao
interface SyncCursorDao {

    @Query("SELECT * FROM sync_cursors WHERE table_name = :table LIMIT 1")
    suspend fun find(table: String): SyncCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cursor: SyncCursorEntity)

    @Query("DELETE FROM sync_cursors")
    suspend fun clear()
}
