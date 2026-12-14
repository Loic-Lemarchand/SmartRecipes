package com.smartrecipes.shared.data.sync

import com.google.crypto.tink.Aead
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.logging.AppLogger
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Entrée du coffre : une écriture non envoyée (design §7.9). */
@Serializable
data class VaultEntry(
    val tableName: String,
    val rowId: String,
    val op: String,
    val payload: String,
    val updatedAt: Long,
    val seq: Long
)

/**
 * Stockage de fichiers du coffre, abstrait pour les tests (design §7.9). La clé est le
 * `sha256(user_id)` ; sur l'appareil, un fichier `filesDir/unsent/{sha256}.bin`.
 */
interface VaultFileStore {
    suspend fun read(key: String): ByteArray?
    suspend fun write(key: String, bytes: ByteArray)
    suspend fun delete(key: String)
}

/**
 * Coffre des écritures non envoyées (design §7.9). Chiffré par Tink (AEAD, données associées =
 * `user_id`). À la déconnexion, les `pending_writes` restants y sont déposés avant l'effacement
 * de Room ; à la connexion suivante du MÊME utilisateur, ils sont réinjectés. Les entrées d'un
 * autre utilisateur ne sont pas lisibles (clé de fichier et données associées différentes). Durée
 * de conservation : 90 jours.
 */
class UnsentWritesVault(
    private val aead: Aead,
    private val store: VaultFileStore,
    private val json: Json = Json { encodeDefaults = true },
    private val logger: AppLogger = AppLogger
) {

    /** Dépose les écritures de [userId] dans le coffre (chiffrées). Remplace tout contenu existant. */
    suspend fun store(userId: String, entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        val key = keyOf(userId)
        val plaintext = json.encodeToString(
            VaultPayload.serializer(),
            VaultPayload(entries)
        ).toByteArray(Charsets.UTF_8)
        val ciphertext = aead.encrypt(plaintext, userId.toByteArray(Charsets.UTF_8))
        store.write(key, ciphertext)
    }

    /**
     * Ajoute [entries] au coffre de [userId] sans effacer ce qu'il contient déjà (2026-11-09) :
     * écritures non envoyées d'un compte quitté sans déconnexion (session perdue), mises de côté avant
     * le nettoyage du téléphone et réinjectées à sa prochaine connexion. Une même écriture (table,
     * ligne, numéro) n'est gardée qu'une fois.
     */
    suspend fun append(userId: String, entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        val existing = read(userId).orEmpty()
        val merged = (existing + entries).distinctBy { Triple(it.tableName, it.rowId, it.seq) }
        store(userId, merged)
    }

    private suspend fun read(userId: String): List<VaultEntry>? {
        val ciphertext = store.read(keyOf(userId)) ?: return null
        return runCatching {
            val plaintext = aead.decrypt(ciphertext, userId.toByteArray(Charsets.UTF_8))
            json.decodeFromString(VaultPayload.serializer(), String(plaintext, Charsets.UTF_8)).entries
        }.getOrElse {
            logger.warn("vault_decrypt_failed", it)
            null
        }
    }

    /**
     * Réinjecte et vide le coffre de [userId]. Les entrées de plus de 90 jours (anti-résurrection,
     * §4.5) sont abandonnées. Renvoie les écritures à réinsérer dans `pending_writes`.
     */
    suspend fun drain(userId: String, nowMillis: Long): List<PendingWriteEntity> {
        val key = keyOf(userId)
        val ciphertext = store.read(key) ?: return emptyList()
        val payload = runCatching {
            val plaintext = aead.decrypt(ciphertext, userId.toByteArray(Charsets.UTF_8))
            json.decodeFromString(VaultPayload.serializer(), String(plaintext, Charsets.UTF_8))
        }.getOrElse {
            // Clé perdue ou fichier d'un autre utilisateur : supprimer, ne rien réinjecter.
            logger.warn("vault_decrypt_failed", it)
            store.delete(key)
            return emptyList()
        }
        store.delete(key)
        val cutoff = nowMillis - NINETY_DAYS_MILLIS
        return payload.entries
            .filter { it.updatedAt >= cutoff }
            .sortedBy { it.seq }
            .map {
                PendingWriteEntity(
                    tableName = it.tableName,
                    rowId = it.rowId,
                    op = WriteOp.valueOf(it.op),
                    payload = it.payload,
                    updatedAt = it.updatedAt
                )
            }
    }

    /** Supprime le coffre de [userId] (suppression de compte). */
    suspend fun clear(userId: String) = store.delete(keyOf(userId))

    private fun keyOf(userId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(userId.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Serializable
    private data class VaultPayload(val entries: List<VaultEntry>)

    companion object {
        const val NINETY_DAYS_MILLIS = 90L * 24 * 60 * 60 * 1000
    }
}
