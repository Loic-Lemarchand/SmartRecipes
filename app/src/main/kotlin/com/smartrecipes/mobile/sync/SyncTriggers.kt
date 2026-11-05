package com.smartrecipes.mobile.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.logging.AppLogger
import dagger.Lazy
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Déclencheurs de synchronisation du téléphone (design §7.3, §7.4, §7.7) :
 * - connexion (ou session restaurée) → sync complet + sync périodique 6 h ; déconnexion → annulation ;
 * - nouvelle écriture en file → push (regroupé sur [PUSH_DEBOUNCE_MS]) ;
 * - retour au premier plan → sync si le dernier date de plus de 30 s ([onForeground]).
 */
@Singleton
class SyncTriggers @Inject constructor(
    private val scheduler: SyncScheduler,
    private val auth: Lazy<Auth>,
    private val pendingDao: Lazy<PendingWriteDao>,
    private val coordinator: Lazy<SyncCoordinator>
) {
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            guarded("sync_session_trigger_unavailable") {
                auth.get().sessionStatus.collect { status ->
                    when (status) {
                        is SessionStatus.Authenticated -> {
                            scheduler.schedulePeriodic()
                            scheduler.requestSync()
                        }
                        is SessionStatus.NotAuthenticated -> scheduler.cancelAll()
                        else -> Unit
                    }
                }
            }
        }
        scope.launch {
            guarded("sync_push_trigger_unavailable") {
                pendingDao.get().observeCount()
                    .debounce(PUSH_DEBOUNCE_MS)
                    .filter { it > 0 }
                    .collect { scheduler.requestPush() }
            }
        }
    }

    fun onForeground() {
        val last = coordinator.get().lastSuccessAtMillis
        if (last == null || System.currentTimeMillis() - last > FOREGROUND_MIN_INTERVAL_MS) scheduler.requestSync()
    }

    private suspend inline fun guarded(code: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.error("$code type=${e::class.simpleName}")
        }
    }

    private companion object {
        const val PUSH_DEBOUNCE_MS = 1_500L
        const val FOREGROUND_MIN_INTERVAL_MS = 30_000L
    }
}
