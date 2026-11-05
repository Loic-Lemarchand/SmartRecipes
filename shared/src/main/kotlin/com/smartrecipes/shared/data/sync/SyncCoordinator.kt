package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Issue d'un passage de synchronisation, traduite par les workers en résultat WorkManager. */
enum class SyncRunResult {
    /** Terminé (ou rien à faire). */
    SUCCESS,

    /** Aucun utilisateur connecté : rien n'est envoyé ni tiré. */
    SKIPPED,

    /** Erreur transitoire (réseau, 5xx, 429) : à réessayer plus tard. */
    RETRY,

    /** Session refusée même après rafraîchissement : attendre une nouvelle connexion. */
    SESSION_EXPIRED,

    /** Erreur non transitoire : réessayer ne changerait rien. */
    FAILED
}

/**
 * Point d'entrée unique du push et du sync complet (design §7.3, §7.4) : un seul passage à la
 * fois (Mutex partagé par les workers et l'UI), push jusqu'à vider la file, puis pull. Met à jour
 * [SyncStatusStore] ; une erreur ne modifie jamais Room ni la file (Ex. 6.5).
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val pushRunner: PushRunner,
    private val pendingDao: PendingWriteDao,
    private val currentUser: CurrentUserProvider,
    private val status: SyncStatusStore,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()

    @Volatile
    var lastSuccessAtMillis: Long? = null
        private set

    /** Vide la file d'écritures. */
    suspend fun push(): SyncRunResult = mutex.withLock {
        if (currentUser.currentUserId() == null) return SyncRunResult.SKIPPED
        pushUntilEmpty().also { report(it) }
    }

    /** Push puis pull de toutes les tables (Ex. 6.3). */
    suspend fun sync(): SyncRunResult = mutex.withLock {
        if (currentUser.currentUserId() == null) return SyncRunResult.SKIPPED
        status.setSyncing()
        val pushed = pushUntilEmpty()
        val result = if (pushed != SyncRunResult.SUCCESS) pushed else pull()
        if (result == SyncRunResult.SUCCESS) lastSuccessAtMillis = now()
        report(result)
        result
    }

    private var rejectedSinceLastReport = 0

    private suspend fun pushUntilEmpty(): SyncRunResult {
        repeat(MAX_PUSH_PASSES) {
            val outcome = pushRunner.runOnce()
            rejectedSinceLastReport += outcome.rejected
            when {
                outcome.sessionExpired -> return SyncRunResult.SESSION_EXPIRED
                outcome.retry -> return SyncRunResult.RETRY
                // Rien n'a bougé (file vide) ou plus rien à envoyer.
                outcome.pushed + outcome.rejected == 0 || pendingDao.count() == 0 -> return SyncRunResult.SUCCESS
            }
        }
        return SyncRunResult.SUCCESS
    }

    private suspend fun pull(): SyncRunResult = try {
        engine.pull()
        SyncRunResult.SUCCESS
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        // Jamais le message : il contient l'URL et les en-têtes de la requête.
        AppLogger.warn("pull_failed http=${e.statusCode}")
        when (SupabaseRemoteWriter.failureClassOf(e.statusCode)) {
            PushFailureClass.SESSION -> SyncRunResult.SESSION_EXPIRED
            PushFailureClass.TRANSIENT -> SyncRunResult.RETRY
            PushFailureClass.DEFINITIVE -> SyncRunResult.FAILED
        }
    } catch (e: IOException) {
        AppLogger.warn("pull_transient type=${e::class.simpleName}")
        SyncRunResult.RETRY
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        AppLogger.warn("pull_failed type=${e::class.simpleName}")
        SyncRunResult.FAILED
    }

    private suspend fun report(result: SyncRunResult) {
        when (result) {
            SyncRunResult.SUCCESS -> {
                val pending = pendingDao.count()
                when {
                    rejectedSinceLastReport > 0 -> status.setError(SyncErrorCause.REJECTED)
                    pending > 0 -> status.setPending(pending)
                    else -> status.setUpToDate(lastSuccessAtMillis)
                }
                rejectedSinceLastReport = 0
            }
            SyncRunResult.RETRY -> status.setError(SyncErrorCause.NETWORK)
            SyncRunResult.SESSION_EXPIRED -> status.setError(SyncErrorCause.SESSION_EXPIRED)
            SyncRunResult.FAILED -> status.setError(SyncErrorCause.SERVER)
            SyncRunResult.SKIPPED -> Unit
        }
    }

    companion object {
        /** Passages de push successifs au plus par exécution (écritures arrivées pendant l'envoi). */
        const val MAX_PUSH_PASSES = 5
    }
}
