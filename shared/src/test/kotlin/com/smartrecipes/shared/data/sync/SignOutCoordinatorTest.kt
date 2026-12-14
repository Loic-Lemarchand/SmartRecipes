package com.smartrecipes.shared.data.sync

import com.google.crypto.tink.Aead
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class SignOutFakeDao(initial: List<PendingWriteEntity>) : PendingWriteDao {
    val rows = initial.toMutableList()
    override suspend fun find(table: String, rowId: String) =
        rows.firstOrNull { it.tableName == table && it.rowId == rowId }
    override suspend fun insert(entity: PendingWriteEntity): Long {
        rows.add(entity)
        return entity.seq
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

private class FakeVaultAead : Aead {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?) =
        plaintext + (associatedData ?: ByteArray(0))
    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray {
        val ad = associatedData ?: ByteArray(0)
        return ciphertext.copyOfRange(0, ciphertext.size - ad.size)
    }
}

private class MemVaultStore : VaultFileStore {
    val files = mutableMapOf<String, ByteArray>()
    override suspend fun read(key: String) = files[key]
    override suspend fun write(key: String, bytes: ByteArray) {
        files[key] = bytes
    }
    override suspend fun delete(key: String) {
        files.remove(key)
    }
}

class SignOutCoordinatorTest {

    private val user = "11111111-1111-4111-8111-111111111111"
    private val now = 2_000_000_000_000L

    private fun pending(seq: Long) = PendingWriteEntity(
        seq = seq,
        tableName = "recipes",
        rowId = "r$seq",
        op = WriteOp.UPSERT,
        payload = "{}",
        updatedAt = now - 1000 + seq
    )

    @Test
    fun `les ecritures restantes vont au coffre puis la base est videe`() = runTest {
        val dao = SignOutFakeDao(listOf(pending(1), pending(2)))
        val vaultStore = MemVaultStore()
        val vault = UnsentWritesVault(FakeVaultAead(), vaultStore)
        var wiped = false

        val coordinator = SignOutCoordinator(
            pendingWriteDao = dao,
            pusher = { /* push ne vide rien (hors ligne) */ },
            vault = vault,
            wiper = { wiped = true }
        )

        coordinator.signOut(user, attemptPush = true)

        assertTrue(vaultStore.files.isNotEmpty(), "les écritures ont été déposées au coffre")
        assertTrue(wiped, "la base locale a été vidée")
        // Réinjection : le coffre restitue les 2 écritures.
        assertEquals(2, vault.drain(user, now).size)
    }

    @Test
    fun `un push qui echoue ne bloque pas la deconnexion`() = runTest {
        val dao = SignOutFakeDao(listOf(pending(1)))
        val vault = UnsentWritesVault(FakeVaultAead(), MemVaultStore())
        var wiped = false
        val coordinator = SignOutCoordinator(
            pendingWriteDao = dao,
            pusher = { throw RuntimeException("réseau indisponible") },
            vault = vault,
            wiper = { wiped = true }
        )
        coordinator.signOut(user, attemptPush = true)
        assertTrue(wiped)
    }
}
