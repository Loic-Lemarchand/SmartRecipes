package com.smartrecipes.shared.data.auth

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")
private val Context.installationDataStore: DataStore<Preferences> by preferencesDataStore(name = "installation")

/**
 * [SessionBlobStore] persistant sur l'appareil (DataStore dédié « session »). Les octets chiffrés
 * sont encodés en base64. Effacé par `LocalDataWiper` à la déconnexion (design §7.9).
 */
class DataStoreSessionBlobStore(private val context: Context) : SessionBlobStore {

    private val key = stringPreferencesKey("session_blob_b64")

    override suspend fun read(): ByteArray? {
        val b64 = context.sessionDataStore.data.first()[key] ?: return null
        return runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull()
    }

    override suspend fun write(bytes: ByteArray) {
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        context.sessionDataStore.edit { it[key] = b64 }
    }

    override suspend fun clear() {
        context.sessionDataStore.edit { it.remove(key) }
    }
}

/**
 * Identifiant d'installation stable (design §4.6, §7.9). Sert de `device_id` à la montre ;
 * il survit aux déconnexions (jamais effacé par `LocalDataWiper`), et ne change qu'à la
 * réinstallation de l'app ou l'effacement des données par le système. DataStore dédié.
 */
class InstallationId(private val context: Context) {

    private val key = stringPreferencesKey("installation_id")

    /** Renvoie l'id existant ou en crée un (UUID v4) à la première lecture. */
    suspend fun get(): UUID {
        val existing = context.installationDataStore.data.first()[key]
        if (existing != null) {
            runCatching { return UUID.fromString(existing) }
        }
        val generated = UUID.randomUUID()
        context.installationDataStore.edit { it[key] = generated.toString() }
        return generated
    }
}
