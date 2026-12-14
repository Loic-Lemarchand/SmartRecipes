package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.dao.SyncCursorDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.SyncCursorEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class CoordinatorFakeDao : PendingWriteDao {
    val rows = mutableListOf<PendingWriteEntity>()
    private var seq = 1L
    fun add(table: String, rowId: String) {
        rows.add(
            PendingWriteEntity(
                seq = seq++,
                tableName = table,
                rowId = rowId,
                op = WriteOp.UPSERT,
                payload = "{}",
                updatedAt = 1
            )
        )
    }
    override suspend fun find(table: String, rowId: String) =
        rows.firstOrNull { it.tableName == table && it.rowId == rowId }
    override suspend fun insert(entity: PendingWriteEntity): Long = 0
    override suspend fun updateCoalesced(seq: Long, op: String, payload: String, updatedAt: Long) = Unit
    override suspend fun allOrdered() = rows.sortedBy { it.seq }
    override fun observeAll(): Flow<List<PendingWriteEntity>> = flowOf(rows)
    override suspend fun count(): Int = rows.size
    override fun observeCount(): Flow<Int> = flowOf(rows.size)
    override suspend fun deleteByRow(table: String, rowId: String) {
        rows.removeAll { it.tableName == table && it.rowId == rowId }
    }
    override suspend fun deleteBySeq(seq: Long) {
        rows.removeAll { it.seq == seq }
    }
    override suspend fun clear() = rows.clear()
}

private class MemoryCursorDao : SyncCursorDao {
    val map = mutableMapOf<String, SyncCursorEntity>()
    override suspend fun find(table: String) = map[table]
    override suspend fun upsert(cursor: SyncCursorEntity) {
        map[cursor.tableName] = cursor
    }
    override suspend fun clear() = map.clear()
}

/** Tests du coordinateur push → pull (design §7.3, §7.4, §7.8). */
class SyncCoordinatorTest {

    private val user = object : CurrentUserProvider {
        override fun currentUserId(): UUID? = UUID.randomUUID()
    }
    private val noUser = object : CurrentUserProvider {
        override fun currentUserId(): UUID? = null
    }

    private class Writer(var result: PushResult = PushResult.Success) : RemoteWriter {
        val sent = mutableListOf<String>()
        override suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>): PushResult {
            sent += rows.map { it.rowId }
            return result
        }
        override suspend fun sendOne(row: PendingWriteEntity) = sendBatch(row.tableName, row.op.name, listOf(row))
        override suspend fun refreshSession() = false
    }

    private class Gateway(var failure: Exception? = null) : RemoteGateway {
        val pulledTables = mutableListOf<String>()
        override suspend fun pullPage(
            table: String,
            fromSyncedAtMillis: Long,
            fromId: String,
            limit: Int
        ): List<RemoteRow> {
            failure?.let { throw it }
            pulledTables += table
            return emptyList()
        }
    }

    private val applier = object : MergeApplier {
        override suspend fun pendingUpdatedAt(table: String, id: String): Long? = null
        override suspend fun applyUpsert(table: String, id: String) = Unit
        override suspend fun applyDelete(table: String, id: String) = Unit
    }

    private fun coordinator(
        dao: CoordinatorFakeDao,
        writer: Writer,
        gateway: Gateway,
        status: SyncStatusStore = SyncStatusStore(),
        currentUser: CurrentUserProvider = user,
        gatewayOverride: RemoteGateway = gateway,
        isFirstDownload: suspend () -> Boolean = { false }
    ): SyncCoordinator {
        val runner = PushRunner(dao, writer)
        val engine =
            SyncEngine(
                gatewayOverride,
                applier,
                SyncCursorStore(MemoryCursorDao()),
                { runner.runOnce() },
                listOf("recipes", "steps")
            )
        return SyncCoordinator(
            engine,
            runner,
            dao,
            currentUser,
            status,
            now = { 42L },
            isFirstDownload = isFirstDownload
        )
    }

    @Test
    fun `premier telechargement signale pendant le pull puis retombe`() = runTest {
        val status = SyncStatusStore()
        val seen = mutableListOf<Boolean>()
        val watching = object : RemoteGateway {
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                emptyList<RemoteRow>().also { seen += status.firstDownload.value }
        }
        val c = coordinator(CoordinatorFakeDao(), Writer(), Gateway(), status, gatewayOverride = watching) { true }

        assertEquals(SyncRunResult.SUCCESS, c.sync())
        assertEquals(listOf(true, true), seen)
        assertEquals(false, status.firstDownload.value)
    }

    @Test
    fun `premier telechargement retombe aussi en cas d'echec`() = runTest {
        val status = SyncStatusStore()
        val c = coordinator(
            CoordinatorFakeDao(),
            Writer(),
            Gateway(failure = IOException("offline")),
            status,
            gatewayOverride = Gateway(failure = IOException("offline"))
        ) { true }

        assertEquals(SyncRunResult.RETRY, c.sync())
        assertEquals(false, status.firstDownload.value)
    }

    @Test
    fun `sync ordinaire ne signale pas de premier telechargement`() = runTest {
        val status = SyncStatusStore()
        var seen = false
        val watching = object : RemoteGateway {
            override suspend fun pullPage(table: String, fromSyncedAtMillis: Long, fromId: String, limit: Int) =
                emptyList<RemoteRow>().also { seen = seen || status.firstDownload.value }
        }
        coordinator(CoordinatorFakeDao(), Writer(), Gateway(), status, gatewayOverride = watching).sync()
        assertEquals(false, seen)
    }

    @Test
    fun `sans utilisateur rien n'est envoye ni tire`() = runTest {
        val dao = CoordinatorFakeDao().apply { add("recipes", "r1") }
        val writer = Writer()
        val gateway = Gateway()
        val result = coordinator(dao, writer, gateway, currentUser = noUser).sync()
        assertEquals(SyncRunResult.SKIPPED, result)
        assertTrue(writer.sent.isEmpty())
        assertTrue(gateway.pulledTables.isEmpty())
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun `push puis pull de chaque table, etat a jour`() = runTest {
        val dao = CoordinatorFakeDao().apply {
            add("recipes", "r1")
            add("steps", "s1")
        }
        val writer = Writer()
        val gateway = Gateway()
        val status = SyncStatusStore()
        val c = coordinator(dao, writer, gateway, status)

        assertEquals(SyncRunResult.SUCCESS, c.sync())
        assertEquals(listOf("r1", "s1"), writer.sent)
        assertEquals(listOf("recipes", "steps"), gateway.pulledTables)
        assertTrue(dao.rows.isEmpty())
        assertEquals(SyncState.UpToDate(42L), status.state.value)
        assertEquals(42L, c.lastSuccessAtMillis)
    }

    @Test
    fun `push transitoire, pas de pull et file conservee`() = runTest {
        val dao = CoordinatorFakeDao().apply { add("recipes", "r1") }
        val gateway = Gateway()
        val status = SyncStatusStore()
        val c = coordinator(dao, Writer(PushResult.Failure(PushFailureClass.TRANSIENT, "network")), gateway, status)

        assertEquals(SyncRunResult.RETRY, c.sync())
        assertTrue(gateway.pulledTables.isEmpty())
        assertEquals(1, dao.rows.size)
        assertEquals(SyncState.Error(SyncErrorCause.NETWORK), status.state.value)
    }

    @Test
    fun `pull hors ligne a reessayer`() = runTest {
        val c = coordinator(CoordinatorFakeDao(), Writer(), Gateway(failure = IOException("offline")))
        assertEquals(SyncRunResult.RETRY, c.sync())
    }

    @Test
    fun `une ligne rejetee est signalee mais n'arrete pas le sync`() = runTest {
        val dao = CoordinatorFakeDao().apply { add("recipes", "r1") }
        val gateway = Gateway()
        val status = SyncStatusStore()
        val c = coordinator(dao, Writer(PushResult.Failure(PushFailureClass.DEFINITIVE, "23514")), gateway, status)

        assertEquals(SyncRunResult.SUCCESS, c.sync())
        assertTrue(dao.rows.isEmpty(), "le rejet définitif est retiré de la file")
        assertEquals(listOf("recipes", "steps"), gateway.pulledTables)
        assertEquals(SyncState.Error(SyncErrorCause.REJECTED), status.state.value)
    }

    @Test
    fun `changement de compte - file videe sous le verrou, refus comptes`() = runTest {
        val dao = CoordinatorFakeDao().apply { add("recipes", "r1") }
        val c = coordinator(dao, Writer(), Gateway())
        val (sent, pending) = c.whileSwitchingAccount { pushAll() to pendingCount() }
        assertTrue(sent)
        assertEquals(0, pending)

        val rejectedDao = CoordinatorFakeDao().apply { add("recipes", "r2") }
        val rejecting =
            coordinator(rejectedDao, Writer(PushResult.Failure(PushFailureClass.DEFINITIVE, "42501")), Gateway())
        val refused = rejecting.whileSwitchingAccount { pushAll() to rejectedCount }
        assertEquals(false to 1, refused)
    }

    @Test
    fun `changement de compte hors ligne - la file est gardee`() = runTest {
        val dao = CoordinatorFakeDao().apply { add("recipes", "r1") }
        val c = coordinator(dao, Writer(PushResult.Failure(PushFailureClass.TRANSIENT, "network")), Gateway())
        val pending = c.whileSwitchingAccount {
            pushAll()
            pendingCount()
        }
        assertEquals(1, pending)
    }
}
