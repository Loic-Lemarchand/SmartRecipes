package com.smartrecipes.wear.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.logging.AppLogger
import dagger.Lazy
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Synchronisation autonome de la montre (design §9.4, §12.3) : elle parle directement à Supabase,
 * sans l'application téléphone. Sync complet à la connexion (MainActivity) et à l'ouverture (au plus toutes les
 * 30 s), push dès qu'une écriture est en file (favori, étape, case cochée).
 */
@Singleton
class WatchSync @Inject constructor(
    private val pendingDao: Lazy<PendingWriteDao>,
    private val coordinator: Lazy<SyncCoordinator>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val foreground = Mutex()

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            guarded("watch_sync_push_trigger_unavailable") {
                pendingDao.get().observeCount()
                    .debounce(PUSH_DEBOUNCE_MS)
                    .filter { it > 0 }
                    .collect { coordinator.get().push() }
            }
        }
    }

    /**
     * Connexion, ouverture ou retour au premier plan. Les demandes se suivent sans se chevaucher : au
     * lancement il en arrive deux, la seconde ne refait rien si la première vient de réussir.
     */
    fun onForeground() {
        scope.launch {
            foreground.withLock {
                val last = coordinator.get().lastSuccessAtMillis
                if (last != null && System.currentTimeMillis() - last <= MIN_INTERVAL_MS) return@withLock
                guarded("watch_sync_failed") { coordinator.get().sync() }
            }
        }
    }

    private suspend inline fun guarded(code: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("$code type=${e::class.simpleName}")
        }
    }

    private companion object {
        const val PUSH_DEBOUNCE_MS = 1_500L
        const val MIN_INTERVAL_MS = 30_000L
    }
}
