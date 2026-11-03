package com.smartrecipes.shared.data.auth

import com.google.crypto.tink.Aead
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.serialization.json.Json

/**
 * Stockage d'octets opaque pour la session chiffrée. Implémenté par un DataStore sur l'appareil,
 * et par un stockage en mémoire dans les tests (round-trip sans Keystore).
 */
interface SessionBlobStore {
    suspend fun read(): ByteArray?
    suspend fun write(bytes: ByteArray)
    suspend fun clear()
}

/**
 * [SessionManager] supabase-kt chiffrant le JSON de session avec Tink (AEAD AES-256-GCM, jeu de
 * clés protégé par le Keystore via [TinkAeadProvider]), design §8. Le JSON chiffré est écrit dans
 * un [SessionBlobStore] dédié. Un échec de déchiffrement (clé perdue) efface la session et renvoie
 * `null` (supabase-kt déconnecte alors proprement) ; journal WARN `session_decrypt_failed`
 * (jamais de contenu).
 */
class EncryptedSessionManager(
    private val aead: Aead,
    private val store: SessionBlobStore,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    },
    private val logger: AppLogger = AppLogger
) : SessionManager {

    private val associatedData = "smartrecipes-session".toByteArray(Charsets.UTF_8)

    override suspend fun saveSession(session: UserSession) {
        val plaintext = json.encodeToString(UserSession.serializer(), session).toByteArray(Charsets.UTF_8)
        val ciphertext = aead.encrypt(plaintext, associatedData)
        store.write(ciphertext)
    }

    override suspend fun loadSession(): UserSession? {
        val ciphertext = store.read() ?: return null
        return runCatching {
            val plaintext = aead.decrypt(ciphertext, associatedData)
            json.decodeFromString(UserSession.serializer(), String(plaintext, Charsets.UTF_8))
        }.getOrElse {
            // Clé Keystore perdue ou données corrompues : effacer et renvoyer null.
            logger.warn("session_decrypt_failed", it)
            runCatching { store.clear() }
            null
        }
    }

    override suspend fun deleteSession() {
        store.clear()
    }
}
