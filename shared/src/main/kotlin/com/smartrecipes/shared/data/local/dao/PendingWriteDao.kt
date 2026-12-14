package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import kotlinx.coroutines.flow.Flow

/** Accès à la file des écritures en attente (design §7.2). */
@Dao
interface PendingWriteDao {

    @Query("SELECT * FROM pending_writes WHERE table_name = :table AND row_id = :rowId LIMIT 1")
    suspend fun find(table: String, rowId: String): PendingWriteEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: PendingWriteEntity): Long

    /** Remplace une ligne existante en CONSERVANT son `seq` (coalescence, §7.2). */
    @Query(
        "UPDATE pending_writes SET op = :op, payload = :payload, updated_at = :updatedAt, " +
            "attempts = 0, next_attempt_at = 0, last_error = NULL WHERE seq = :seq"
    )
    suspend fun updateCoalesced(seq: Long, op: String, payload: String, updatedAt: Long)

    @Query("SELECT * FROM pending_writes ORDER BY seq ASC")
    suspend fun allOrdered(): List<PendingWriteEntity>

    @Query("SELECT * FROM pending_writes ORDER BY seq ASC")
    fun observeAll(): Flow<List<PendingWriteEntity>>

    @Query("SELECT COUNT(*) FROM pending_writes")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM pending_writes")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM pending_writes WHERE table_name = :table AND row_id = :rowId")
    suspend fun deleteByRow(table: String, rowId: String)

    @Query("DELETE FROM pending_writes WHERE seq = :seq")
    suspend fun deleteBySeq(seq: Long)

    @Query("DELETE FROM pending_writes")
    suspend fun clear()
}
