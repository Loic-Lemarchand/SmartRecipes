package com.smartrecipes.shared.data.auth

import com.google.crypto.tink.Aead
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Faux AEAD : XOR réversible avec vérification de l'`associatedData` (suffisant pour le test). */
private class FakeAead(private val key: Byte = 0x5A) : Aead {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray {
        val ad = associatedData ?: ByteArray(0)
        return ByteArray(plaintext.size) { (plaintext[it].toInt() xor key.toInt()).toByte() } + ad
    }

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray {
        val ad = associatedData ?: ByteArray(0)
        val body = ciphertext.copyOfRange(0, ciphertext.size - ad.size)
        val tail = ciphertext.copyOfRange(ciphertext.size - ad.size, ciphertext.size)
        require(tail.contentEquals(ad)) { "associated data mismatch" }
        return ByteArray(body.size) { (body[it].toInt() xor key.toInt()).toByte() }
    }
}

/** Stockage d'octets en mémoire. */
private class InMemoryBlobStore : SessionBlobStore {
    private var bytes: ByteArray? = null
    override suspend fun read(): ByteArray? = bytes
    override suspend fun write(bytes: ByteArray) {
        this.bytes = bytes
    }
    override suspend fun clear() {
        bytes = null
    }
}

class EncryptedSessionManagerTest {

    private fun session() = UserSession(
        accessToken = "access-123",
        refreshToken = "refresh-456",
        expiresIn = 3600,
        tokenType = "bearer"
    )

    @Test
    fun `sauvegarde puis chargement restitue la session`() = runBlocking {
        val store = InMemoryBlobStore()
        val mgr = EncryptedSessionManager(FakeAead(), store)

        mgr.saveSession(session())
        val loaded = mgr.loadSession()!!

        assertEquals("access-123", loaded.accessToken)
        assertEquals("refresh-456", loaded.refreshToken)
        assertEquals("bearer", loaded.tokenType)
    }

    @Test
    fun `le blob stocke est chiffre (pas en clair)`() = runBlocking {
        val store = InMemoryBlobStore()
        val mgr = EncryptedSessionManager(FakeAead(), store)

        mgr.saveSession(session())
        val raw = String(store.read()!!, Charsets.ISO_8859_1)
        // Le token en clair ne doit pas apparaître tel quel dans le blob chiffré.
        assert(!raw.contains("access-123")) { "le token ne doit pas être stocké en clair" }
    }

    @Test
    fun `absence de session renvoie null`() {
        val mgr = EncryptedSessionManager(FakeAead(), InMemoryBlobStore())
        assertNull(runBlocking { mgr.loadSession() })
    }

    @Test
    fun `echec de dechiffrement efface la session et renvoie null`() = runBlocking {
        // Chiffré avec une clé, puis corrompu : le déchiffrement échoue.
        val store = InMemoryBlobStore()
        EncryptedSessionManager(FakeAead(key = 0x11), store).saveSession(session())
        store.write(byteArrayOf(1, 2, 3)) // blob corrompu

        val mgr = EncryptedSessionManager(FakeAead(key = 0x11), store)
        assertNull(mgr.loadSession())
        // La session corrompue a été effacée.
        assertNull(store.read())
    }

    @Test
    fun `deleteSession efface le blob`() = runBlocking {
        val store = InMemoryBlobStore()
        val mgr = EncryptedSessionManager(FakeAead(), store)
        mgr.saveSession(session())
        mgr.deleteSession()
        assertNull(store.read())
    }
}
