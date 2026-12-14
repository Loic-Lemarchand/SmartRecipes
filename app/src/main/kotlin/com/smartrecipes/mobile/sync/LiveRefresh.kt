package com.smartrecipes.mobile.sync

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.HouseholdDao
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.logging.AppLogger
import dagger.Lazy
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Mise à jour en direct du partage (N10, 2026-12-08). Sans elle, ce que les autres membres de la
 * famille ajoutent n'arrivait qu'au prochain sync (retour dans l'application, toutes les 6 h).
 * - [follow] : tant que l'écran Courses ou Planning est affiché, liste et planning sont relus à
 *   l'ouverture, puis toutes les [INTERVAL_MS] si l'utilisateur est dans une famille ;
 * - [refreshNow] : « tirer pour actualiser ».
 * Seules les tables de la famille sont relues (curseurs incrémentaux : presque rien ne transite).
 */
@Singleton
class LiveRefresh @Inject constructor(
    private val coordinator: Lazy<SyncCoordinator>,
    private val households: HouseholdDao,
    private val currentUser: CurrentUserProvider
) {
    private val _refreshing = MutableStateFlow(false)

    /** Actualisation demandée à la main en cours (indicateur de « tirer pour actualiser »). */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** À appeler tant que l'écran est visible (annulé quand il ne l'est plus). */
    suspend fun follow() {
        refresh()
        while (inFamily()) {
            delay(INTERVAL_MS)
            refresh()
        }
    }

    /** « Tirer pour actualiser ». */
    suspend fun refreshNow() {
        _refreshing.value = true
        try {
            refresh()
        } finally {
            _refreshing.value = false
        }
    }

    private suspend fun inFamily(): Boolean {
        val user = currentUser.currentUserId()?.toString() ?: return false
        return households.familyOf(user) != null
    }

    private suspend fun refresh() {
        try {
            coordinator.get().refresh(SyncTable.FAMILY_LIVE)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // Hors ligne ou serveur indisponible : la prochaine fois.
            AppLogger.warn("live_refresh_failed type=${e::class.simpleName}")
        }
    }

    private companion object {
        const val INTERVAL_MS = 15_000L
    }
}
