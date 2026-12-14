package com.smartrecipes.shared.data.sync

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fichiers du coffre des écritures non envoyées (design §7.9) : `filesDir/unsent/{clé}.bin`, dans le
 * stockage privé de l'application (jamais sauvegardé : `allowBackup=false`). Branché le 2026-11-08 :
 * une déconnexion hors ligne effaçait les modifications pas encore envoyées.
 */
class FileVaultStore(private val dir: File) : VaultFileStore {

    override suspend fun read(key: String): ByteArray? = withContext(Dispatchers.IO) {
        file(key).takeIf { it.isFile }?.readBytes()
    }

    override suspend fun write(key: String, bytes: ByteArray) {
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val target = file(key)
            val temp = File(dir, "${target.name}.tmp")
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
        }
    }

    override suspend fun delete(key: String) {
        withContext(Dispatchers.IO) { file(key).delete() }
    }

    /** La clé est un sha256 hexadécimal : aucun caractère de chemin possible. */
    private fun file(key: String) = File(dir, "${key.filter { it.isLetterOrDigit() }}.bin")
}
