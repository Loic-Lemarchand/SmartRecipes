package com.smartrecipes.mobile.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.sync.LocalDataWiper
import com.smartrecipes.shared.data.sync.PendingOwner
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.data.sync.UnsentWritesVault
import com.smartrecipes.shared.data.sync.VaultEntry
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
    private val coordinator: Lazy<SyncCoordinator>,
    private val wiper: Lazy<LocalDataWiper>,
    private val vault: Lazy<UnsentWritesVault>
) {
    /** Utilisateur dont la copie locale a déjà été vérifiée (évite de refaire la purge à chaque jeton). */
    @Volatile
    private var checkedOwner: String? = null

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            guarded("sync_session_trigger_unavailable") {
                auth.get().sessionStatus.collect { status ->
                    when (status) {
                        is SessionStatus.Authenticated -> {
                            keepOnlyDataOf(status.session.user?.id ?: auth.get().currentUserOrNull()?.id)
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

    /**
     * Garde-fou (2026-11-08) : à chaque nouvel utilisateur (démarrage, connexion, déconnexion, session
     * expirée), la copie locale ne garde que SES données ; celles d'un autre compte disparaissent du
     * téléphone. Sous le verrou de sync : un changement de compte en cours (fusion d'un invité) se
     * termine d'abord, et c'est l'utilisateur présent APRÈS l'attente qui compte (une fusion annulée
     * rétablit l'invité : ses données ne doivent pas être effacées au nom du compte).
     * Les écritures déposées dans le coffre à la déconnexion de CE compte sont ensuite réinjectées.
     */
    private suspend fun keepOnlyDataOf(statusUser: String?) {
        if (statusUser == null || statusUser == checkedOwner) return
        try {
            coordinator.get().whileSwitchingAccount {
                val current = auth.get().currentUserOrNull()?.id ?: return@whileSwitchingAccount
                stashForeignWrites(current)
                val removed = wiper.get().purgeForeign(current)
                if (removed > 0) AppLogger.warn("foreign_local_data_purged rows=$removed")
                val restored = vault.get().drain(current, System.currentTimeMillis())
                restored.forEach { pendingDao.get().insert(it.copy(accountId = current)) }
                if (restored.isNotEmpty()) AppLogger.info("unsent_writes_restored count=${restored.size}")
                checkedOwner = current
            }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.error("foreign_local_data_purge_failed type=${e::class.simpleName}")
        }
    }

    /**
     * Écritures non envoyées d'un autre compte (session perdue sans déconnexion) : mises dans SON
     * coffre chiffré avant le nettoyage, pour être envoyées à sa prochaine connexion sur ce téléphone
     * (2026-11-09 ; avant, elles étaient effacées).
     */
    private suspend fun stashForeignWrites(current: String) {
        val byOwner = pendingDao.get().allOrdered()
            .mapNotNull { write -> PendingOwner.of(write)?.takeIf { it != current }?.let { it to write } }
            .groupBy({ it.first }, { it.second })
        byOwner.forEach { (owner, writes) ->
            vault.get().append(
                owner,
                writes.map { VaultEntry(it.tableName, it.rowId, it.op.name, it.payload, it.updatedAt, it.seq) }
            )
            AppLogger.warn("foreign_unsent_writes_kept count=${writes.size}")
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
