package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.SyncCursorDao
import com.smartrecipes.shared.data.local.entity.SyncCursorEntity
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakeCursorDao : SyncCursorDao {
    val map = mutableMapOf<String, SyncCursorEntity>()
    override suspend fun find(table: String) = map[table]
    override suspend fun upsert(cursor: SyncCursorEntity) {
        map[cursor.tableName] = cursor
    }
    override suspend fun clear() {
        map.clear()
    }
}

private class RecordingApplier : MergeApplier {
    val upserts = mutableListOf<String>()
    val deletes = mutableListOf<String>()
    var pending: Long? = null
    override suspend fun pendingUpdatedAt(table: String, id: String): Long? = pending
    override suspend fun applyUpsert(table: String, id: String) {
        upserts.add(id)
    }
    override suspend fun applyDelete(table: String, id: String) {
        deletes.add(id)
    }
}

class SyncEngineTest {

    private fun row(id: String, synced: Long, deleted: Boolean = false) =
        RemoteRow(id = id, syncedAtMillis = synced, updatedAtMillis = synced, deleted = deleted)

    @Test
    fun `pull pagine jusqu'a une page incomplete`() = runTest {
        val applier = RecordingApplier()
        val cursors = SyncCursorStore(FakeCursorDao())
        // Deux pages pleines (pageSize=2) puis une page partielle.
        val pages = ArrayDeque(
            listOf(
                listOf(row("a", 10), row("b", 20)),
                listOf(row("c", 30), row("d", 40)),
                listOf(row("e", 50))
            )
        )
        val gateway = object : RemoteGateway {
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                if (pages.isEmpty()) emptyList() else pages.removeFirst()
        }
        val engine = SyncEngine(gateway, applier, cursors, pusher = { }, tables = listOf("recipes"), pageSize = 2)

        engine.pullTable("recipes")

        assertEquals(listOf("a", "b", "c", "d", "e"), applier.upserts)
        assertEquals(50L, cursors.get("recipes").syncedAtMillis, "le curseur avance au dernier synced_at")
    }

    @Test
    fun `une suppression distante est appliquee`() = runTest {
        val applier = RecordingApplier()
        val cursors = SyncCursorStore(FakeCursorDao())
        val gateway = object : RemoteGateway {
            var done = false
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                if (done) {
                    emptyList()
                } else {
                    done = true
                    listOf(row("x", 10, deleted = true))
                }
        }
        SyncEngine(gateway, applier, cursors, pusher = { }, tables = listOf("recipes"), pageSize = 500)
            .pullTable("recipes")
        assertEquals(listOf("x"), applier.deletes)
    }

    @Test
    fun `pull partiel ne lit que les tables demandees, dans l ordre du sync`() = runTest {
        val asked = mutableListOf<String>()
        val after = mutableListOf<String>()
        val gateway = object : RemoteGateway {
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                emptyList<RemoteRow>().also { asked += table }
        }
        val engine = SyncEngine(
            gateway,
            RecordingApplier(),
            SyncCursorStore(FakeCursorDao()),
            pusher = { },
            tables = listOf("households", "recipes", "shopping_lists", "shopping_items"),
            afterTable = { after += it }
        )
        engine.pull(only = setOf("shopping_items", "households", "shopping_lists"))
        assertEquals(listOf("households", "shopping_lists", "shopping_items"), asked)
        assertEquals(asked, after)
    }

    @Test
    fun `sync effectue le push avant le pull`() = runTest {
        val order = mutableListOf<String>()
        val applier = object : MergeApplier {
            override suspend fun pendingUpdatedAt(table: String, id: String): Long? = null
            override suspend fun applyUpsert(table: String, id: String) {
                order.add("pull:$id")
            }
            override suspend fun applyDelete(table: String, id: String) {}
        }
        val gateway = object : RemoteGateway {
            var done = false
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                if (done) {
                    emptyList()
                } else {
                    done = true
                    listOf(row("a", 10))
                }
        }
        val engine = SyncEngine(
            gateway,
            applier,
            SyncCursorStore(FakeCursorDao()),
            pusher = { order.add("push") },
            tables = listOf("recipes"),
            pageSize = 500
        )
        engine.sync()
        assertTrue(order.indexOf("push") < order.indexOf("pull:a"), "push avant pull")
    }

    @Test
    fun `une ecriture locale plus recente conserve le local pendant le pull`() = runTest {
        val applier = RecordingApplier().apply { pending = 1000 } // local plus récent que le distant
        val gateway = object : RemoteGateway {
            var done = false
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                if (done) {
                    emptyList()
                } else {
                    done = true
                    listOf(row("a", 10))
                }
        }
        SyncEngine(
            gateway,
            applier,
            SyncCursorStore(FakeCursorDao()),
            pusher = { },
            tables = listOf("recipes"),
            pageSize = 500
        )
            .pullTable("recipes")
        assertTrue(applier.upserts.isEmpty(), "le local plus récent n'est pas écrasé")
    }
}
