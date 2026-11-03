package com.smartrecipes.shared.wearauth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.smartrecipes.shared.data.sync.Wiper
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SignOutScope
import kotlinx.coroutines.flow.first

/**
 * Session autonome de la montre (design §9.4, §9.5) : présence d'une session chiffrée et
 * déconnexion locale (révoque SA session seulement, puis efface les données locales).
 */
class WatchSession(
    private val auth: Auth,
    private val wiper: Wiper,
) {

    /** Vrai si une session a été restaurée depuis le stockage chiffré (état Checking, §9.2). */
    suspend fun hasSession(): Boolean {
        auth.awaitInitialization()
        return auth.currentSessionOrNull() != null
    }

    /**
     * `/auth/logout` du téléphone, révocation ou refresh refusé : `signOut(LOCAL)` (best effort,
     * la session peut déjà être révoquée côté serveur) puis `LocalDataWiper` (InstallationId conservé).
     */
    suspend fun signOutLocal() {
        runCatching { auth.signOut(SignOutScope.LOCAL) }
        wiper.wipe()
    }
}

private val Context.watchDeviceDataStore: DataStore<Preferences> by preferencesDataStore(name = "watch_device")

/** [RegistrationFlag] persistant (DataStore dédié, conservé à la déconnexion comme l'InstallationId). */
class DataStoreRegistrationFlag(private val context: Context) : RegistrationFlag {

    private val key = booleanPreferencesKey("device_registration_pending")

    override suspend fun isPending(): Boolean = context.watchDeviceDataStore.data.first()[key] ?: false

    override suspend fun setPending(pending: Boolean) {
        context.watchDeviceDataStore.edit { it[key] = pending }
    }
}
