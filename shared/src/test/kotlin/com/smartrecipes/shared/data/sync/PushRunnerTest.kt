package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakePendingDao : PendingWriteDao {
    val rows = mutableListOf<PendingWriteEntity>()
    private var seq = 1L
    fun add(table: String, rowId: String, op: WriteOp = WriteOp.UPSERT) {
        rows.add(
            PendingWriteEntity(seq = seq++, tableName = table, rowId = rowId, op = op, payload = "{}", updatedAt = seq)
        )
    }
    override suspend fun find(table: String, rowId: String) =
        rows.firstOrNull { it.tableName == table && it.rowId == rowId }
    override suspend fun insert(entity: PendingWriteEntity): Long {
        rows.add(entity.copy(seq = seq++))
        return seq
    }
    override suspend fun updateCoalesced(seq: Long, op: String, payload: String, updatedAt: Long) {}
    override suspend fun allOrdered() = rows.sortedBy { it.seq }
    override fun observeAll(): Flow<List<PendingWriteEntity>> = flowOf(rows)
    override fun observeCount(): Flow<Int> = flowOf(rows.size)
    override suspend fun deleteBySeq(seq: Long) {
        rows.removeAll { it.seq == seq }
    }
    override suspend fun count(): Int = rows.size
    override suspend fun deleteByRow(table: String, rowId: String) {
        rows.removeAll { it.tableName == table && it.rowId == rowId }
    }
    override suspend fun clear() {
        rows.clear()
    }
}

class PushRunnerTest {

    @Test
    fun `un lot avec une ligne rejetee ecrit les 99 autres`() = runTest {
        val dao = FakePendingDao()
        repeat(100) { dao.add("recipes", "r$it") }
        val badRow = dao.rows[42].rowId

        val writer = object : RemoteWriter {
            override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>): PushResult =
                PushResult.Failure(PushFailureClass.DEFINITIVE, "23514") // le lot échoue : isolement
            override suspend fun sendOne(row: PendingWriteEntity): PushResult = if (row.rowId == badRow) {
                PushResult.Failure(PushFailureClass.DEFINITIVE, "23514")
            } else {
                PushResult.Success
            }
            override suspend fun refreshSession(): Boolean = true
        }

        val outcome = PushRunner(dao, writer).runOnce()

        assertEquals(99, outcome.pushed)
        assertEquals(1, outcome.rejected)
        assertFalse(outcome.retry)
        assertTrue(dao.rows.isEmpty(), "toutes les lignes retirées de la file")
    }

    @Test
    fun `un lot entierement valide est pousse`() = runTest {
        val dao = FakePendingDao()
        repeat(5) { dao.add("recipes", "r$it") }
        val writer = object : RemoteWriter {
            override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>) =
                PushResult.Success
            override suspend fun sendOne(row: PendingWriteEntity) = PushResult.Success
            override suspend fun refreshSession() = true
        }
        val outcome = PushRunner(dao, writer).runOnce()
        assertEquals(5, outcome.pushed)
        assertEquals(0, outcome.rejected)
    }

    @Test
    fun `une erreur transitoire demande un nouvel essai sans vider la file`() = runTest {
        val dao = FakePendingDao()
        repeat(3) { dao.add("recipes", "r$it") }
        val writer = object : RemoteWriter {
            override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>) =
                PushResult.Failure(PushFailureClass.TRANSIENT, "503")
            override suspend fun sendOne(row: PendingWriteEntity) = PushResult.Success
            override suspend fun refreshSession() = true
        }
        val outcome = PushRunner(dao, writer).runOnce()
        assertTrue(outcome.retry)
        assertEquals(3, dao.rows.size, "la file est conservée pour un nouvel essai")
    }

    @Test
    fun `un 401 declenche un refresh puis reessaie`() = runTest {
        val dao = FakePendingDao()
        dao.add("recipes", "r0")
        var refreshed = false
        val writer = object : RemoteWriter {
            var firstCall = true
            override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>): PushResult {
                return if (firstCall) {
                    firstCall = false
                    PushResult.Failure(PushFailureClass.SESSION, "401")
                } else {
                    PushResult.Success
                }
            }
            override suspend fun sendOne(row: PendingWriteEntity) = PushResult.Success
            override suspend fun refreshSession(): Boolean {
                refreshed = true
                return true
            }
        }
        val outcome = PushRunner(dao, writer).runOnce()
        assertTrue(refreshed)
        assertEquals(1, outcome.pushed)
    }

    @Test
    fun `un refresh echoue marque la session expiree`() = runTest {
        val dao = FakePendingDao()
        dao.add("recipes", "r0")
        val writer = object : RemoteWriter {
            override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>) =
                PushResult.Failure(PushFailureClass.SESSION, "401")
            override suspend fun sendOne(row: PendingWriteEntity) = PushResult.Success
            override suspend fun refreshSession() = false
        }
        val outcome = PushRunner(dao, writer).runOnce()
        assertTrue(outcome.sessionExpired)
        assertTrue(outcome.retry)
    }
}
