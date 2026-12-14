package com.smartrecipes.shared.data.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Cause d'erreur de synchronisation exposée à l'UI (design §7.8). */
enum class SyncErrorCause { NETWORK, SESSION_EXPIRED, QUOTA, SERVER, REJECTED }

/** État détaillé de synchronisation (design §7.8, EX-65). */
sealed interface SyncState {
    data class UpToDate(val lastSyncAtMillis: Long?) : SyncState
    data object Syncing : SyncState
    data class Pending(val count: Int) : SyncState
    data object Offline : SyncState
    data class Error(val cause: SyncErrorCause) : SyncState
}

/**
 * Expose l'état de synchronisation (design §7.8). Une erreur n'altère jamais Room ni la file ;
 * ce store ne porte que l'état affiché.
 */
class SyncStatusStore {
    private val _state = MutableStateFlow<SyncState>(SyncState.UpToDate(null))
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private val _firstDownload = MutableStateFlow(false)

    /**
     * Premier téléchargement des données du compte (juste après une connexion, curseurs vierges) :
     * la bibliothèque affiche « Récupération de vos recettes… » au lieu d'une page vide (2026-12-14).
     */
    val firstDownload: StateFlow<Boolean> = _firstDownload.asStateFlow()

    fun setFirstDownload(running: Boolean) {
        _firstDownload.value = running
    }

    fun setSyncing() {
        _state.value = SyncState.Syncing
    }
    fun setUpToDate(lastSyncAtMillis: Long?) {
        _state.value = SyncState.UpToDate(lastSyncAtMillis)
    }
    fun setPending(count: Int) {
        _state.value = SyncState.Pending(count)
    }
    fun setOffline() {
        _state.value = SyncState.Offline
    }
    fun setError(cause: SyncErrorCause) {
        _state.value = SyncState.Error(cause)
    }
}
