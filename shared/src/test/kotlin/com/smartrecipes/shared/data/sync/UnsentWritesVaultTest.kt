package com.smartrecipes.shared.data.sync

import com.google.crypto.tink.Aead
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** AEAD factice : XOR + vérification des données associées (user_id). */
private class FakeAead(private val k: Byte = 0x3C) : Aead {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray {
        val ad = associatedData ?: ByteArray(0)
        return ByteArray(plaintext.size) { (plaintext[it].toInt() xor k.toInt()).toByte() } + ad
    }
    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray {
        val ad = associatedData ?: ByteArray(0)
        val body = ciphertext.copyOfRange(0, ciphertext.size - ad.size)
        val tail = ciphertext.copyOfRange(ciphertext.size - ad.size, ciphertext.size)
        require(tail.contentEquals(ad)) { "associated data mismatch (autre utilisateur)" }
        return ByteArray(body.size) { (body[it].toInt() xor k.toInt()).toByte() }
    }
}

private class InMemoryVaultStore : VaultFileStore {
    val files = mutableMapOf<String, ByteArray>()
    override suspend fun read(key: String): ByteArray? = files[key]
    override suspend fun write(key: String, bytes: ByteArray) {
        files[key] = bytes
    }
    override suspend fun delete(key: String) {
        files.remove(key)
    }
}

class UnsentWritesVaultTest {

    private val user = "11111111-1111-4111-8111-111111111111"
    private val now = 1_000_000_000_000L

    private fun entry(seq: Long, updatedAt: Long = now) = VaultEntry("recipes", "r$seq", "UPSERT", "{}", updatedAt, seq)

    @Test
    fun `store puis drain restitue les ecritures dans l'ordre seq`() = runTest {
        val store = InMemoryVaultStore()
        val vault = UnsentWritesVault(FakeAead(), store)

        vault.store(user, listOf(entry(2), entry(1), entry(3)))
        val drained = vault.drain(user, now)

        assertEquals(listOf("r1", "r2", "r3"), drained.map { it.rowId })
        assertTrue(store.files.isEmpty(), "le coffre est vidé après drain")
    }

    @Test
    fun `append garde le contenu deja present, sans doublon`() = runTest {
        val store = InMemoryVaultStore()
        val vault = UnsentWritesVault(FakeAead(), store)

        vault.store(user, listOf(entry(1)))
        vault.append(user, listOf(entry(1), entry(2)))
        vault.append("22222222-2222-4222-8222-222222222222", listOf(entry(9)))

        assertEquals(listOf("r1", "r2"), vault.drain(user, now).map { it.rowId })
    }

    @Test
    fun `proprietaire d'une ecriture lu dans son JSON`() {
        assertEquals(user, PendingOwner.of("""{"id":"r1","owner_id":"$user","title":"Crêpes"}"""))
        assertEquals(user, PendingOwner.of("""{"owner_id" : "$user"}"""))
        assertEquals(null, PendingOwner.of("""{"id":"r1"}"""))
    }

    @Test
    fun `les entrees de plus de 90 jours sont abandonnees`() = runTest {
        val store = InMemoryVaultStore()
        val vault = UnsentWritesVault(FakeAead(), store)
        val old = now - UnsentWritesVault.NINETY_DAYS_MILLIS - 1
        vault.store(user, listOf(entry(1, updatedAt = old), entry(2, updatedAt = now)))

        val drained = vault.drain(user, now)
        assertEquals(listOf("r2"), drained.map { it.rowId })
    }

    @Test
    fun `le coffre d'un autre utilisateur n'est pas lisible`() = runTest {
        val store = InMemoryVaultStore()
        val vault = UnsentWritesVault(FakeAead(), store)
        vault.store(user, listOf(entry(1)))

        // Un autre utilisateur draine : clé de fichier différente → rien.
        val other = "22222222-2222-4222-8222-222222222222"
        val drained = vault.drain(other, now)
        assertTrue(drained.isEmpty())
        // Le coffre du premier utilisateur reste intact.
        assertEquals(1, vault.drain(user, now).size)
    }

    @Test
    fun `un fichier illisible est supprime et ne reinjecte rien`() = runTest {
        val store = InMemoryVaultStore()
        val vault = UnsentWritesVault(FakeAead(k = 0x11), store)
        vault.store(user, listOf(entry(1)))
        // Corrompre le blob.
        val key = store.files.keys.first()
        store.files[key] = byteArrayOf(9, 9, 9)

        val drained = vault.drain(user, now)
        assertTrue(drained.isEmpty())
        assertTrue(store.files.isEmpty(), "fichier illisible supprimé")
    }

    @Test
    fun `clear supprime le coffre`() = runTest {
        val store = InMemoryVaultStore()
        val vault = UnsentWritesVault(FakeAead(), store)
        vault.store(user, listOf(entry(1)))
        vault.clear(user)
        assertTrue(store.files.isEmpty())
    }
}
