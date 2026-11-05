package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** Faux DAO en mémoire pour tester la coalescence sans base Room. */
private class FakePendingWriteDao : PendingWriteDao {
    val rows = mutableListOf<PendingWriteEntity>()
    private var nextSeq = 1L

    override suspend fun find(table: String, rowId: String): PendingWriteEntity? =
        rows.firstOrNull { it.tableName == table && it.rowId == rowId }

    override suspend fun insert(entity: PendingWriteEntity): Long {
        val withSeq = entity.copy(seq = nextSeq++)
        rows.add(withSeq)
        return withSeq.seq
    }

    override suspend fun updateCoalesced(seq: Long, op: String, payload: String, updatedAt: Long) {
        val idx = rows.indexOfFirst { it.seq == seq }
        if (idx >= 0) {
            rows[idx] = rows[idx].copy(
                op = WriteOp.valueOf(op),
                payload = payload,
                updatedAt = updatedAt,
                attempts = 0,
                nextAttemptAt = 0,
                lastError = null
            )
        }
    }

    override suspend fun allOrdered(): List<PendingWriteEntity> = rows.sortedBy { it.seq }
    override fun observeAll(): Flow<List<PendingWriteEntity>> = flowOf(rows.sortedBy { it.seq })
    override fun observeCount(): Flow<Int> = flowOf(rows.size)
    override suspend fun deleteBySeq(seq: Long) {
        rows.removeAll { it.seq == seq }
    }
    override suspend fun count(): Int = rows.size
    override suspend fun deleteByRow(table: String, rowId: String) {
        rows.removeAll { it.tableName == table && it.rowId == rowId }
    }
    override suspend fun clear() = rows.clear()
}

class PendingWriteQueueTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private fun parse(payload: String): JsonObject = json.decodeFromString(JsonObject.serializer(), payload)

    @Test
    fun `une seule ligne par table et row_id (coalescence)`() = runTest {
        val dao = FakePendingWriteDao()
        val queue = PendingWriteQueue(dao)

        queue.enqueue("recipes", "r1", WriteOp.UPSERT, """{"title":"A"}""", 100)
        queue.enqueue("recipes", "r1", WriteOp.UPSERT, """{"title":"B"}""", 200)

        assertEquals(1, dao.rows.size)
        assertEquals("B", parse(dao.rows.first().payload)["title"]!!.toString().trim('"'))
    }

    @Test
    fun `la coalescence conserve le seq initial`() = runTest {
        val dao = FakePendingWriteDao()
        val queue = PendingWriteQueue(dao)

        queue.enqueue("recipes", "a", WriteOp.UPSERT, """{"v":1}""", 10) // seq 1
        queue.enqueue("ingredients", "b", WriteOp.UPSERT, """{"v":2}""", 20) // seq 2
        val seqBefore = dao.find("recipes", "a")!!.seq

        queue.enqueue("recipes", "a", WriteOp.UPSERT, """{"v":3}""", 30) // fusion de seq 1
        val seqAfter = dao.find("recipes", "a")!!.seq

        assertEquals(seqBefore, seqAfter, "le seq doit être conservé lors de la fusion")
        assertEquals(1L, seqAfter)
    }

    @Test
    fun `UPSERT l'emporte sur un PATCH existant`() = runTest {
        val dao = FakePendingWriteDao()
        val queue = PendingWriteQueue(dao)

        queue.enqueue("shopping_items", "s1", WriteOp.PATCH, """{"is_checked":true}""", 100)
        queue.enqueue("shopping_items", "s1", WriteOp.UPSERT, """{"name":"Lait","is_checked":false}""", 200)

        val row = dao.find("shopping_items", "s1")!!
        assertEquals(WriteOp.UPSERT, row.op)
        assertEquals("Lait", parse(row.payload)["name"]!!.toString().trim('"'))
    }

    @Test
    fun `deux PATCH fusionnent leurs colonnes (derniere valeur gagnante)`() = runTest {
        val dao = FakePendingWriteDao()
        val queue = PendingWriteQueue(dao)

        queue.enqueue("profiles", "u1", WriteOp.PATCH, """{"bio":"ancienne","avatar_url":"x"}""", 100)
        queue.enqueue("profiles", "u1", WriteOp.PATCH, """{"bio":"nouvelle"}""", 200)

        val row = dao.find("profiles", "u1")!!
        assertEquals(WriteOp.PATCH, row.op)
        val obj = parse(row.payload)
        assertEquals("nouvelle", obj["bio"]!!.toString().trim('"'))
        assertEquals("x", obj["avatar_url"]!!.toString().trim('"'))
        assertEquals(200L, row.updatedAt)
    }

    @Test
    fun `un PATCH sur un UPSERT existant fusionne dans le payload complet`() = runTest {
        val dao = FakePendingWriteDao()
        val queue = PendingWriteQueue(dao)

        queue.enqueue("shopping_items", "s2", WriteOp.UPSERT, """{"name":"Oeufs","is_checked":false}""", 100)
        queue.enqueue("shopping_items", "s2", WriteOp.PATCH, """{"is_checked":true}""", 200)

        val row = dao.find("shopping_items", "s2")!!
        assertEquals(WriteOp.UPSERT, row.op)
        val obj = parse(row.payload)
        assertEquals("Oeufs", obj["name"]!!.toString().trim('"'))
        assertEquals("true", obj["is_checked"]!!.toString())
    }

    @Test
    fun `enfiler un UPSERT sur profiles est refuse`() = runTest {
        val dao = FakePendingWriteDao()
        val queue = PendingWriteQueue(dao)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                queue.enqueue("profiles", "u1", WriteOp.UPSERT, """{"username":"x"}""", 100)
            }
        }
    }
}
