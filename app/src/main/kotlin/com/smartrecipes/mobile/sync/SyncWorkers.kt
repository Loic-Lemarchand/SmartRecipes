package com.smartrecipes.mobile.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.data.sync.SyncRunResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Résultat WorkManager d'un passage : seul un échec transitoire est réessayé (backoff). */
internal fun SyncRunResult.toWorkResult(): androidx.work.ListenableWorker.Result = when (this) {
    SyncRunResult.RETRY -> androidx.work.ListenableWorker.Result.retry()
    SyncRunResult.FAILED -> androidx.work.ListenableWorker.Result.failure()
    // Session expirée : l'utilisateur doit se reconnecter, la file est conservée.
    SyncRunResult.SUCCESS, SyncRunResult.SKIPPED, SyncRunResult.SESSION_EXPIRED ->
        androidx.work.ListenableWorker.Result.success()
}

/** Vide la file `pending_writes` (design §7.3). */
@HiltWorker
class PushWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val coordinator: SyncCoordinator
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = coordinator.push().toWorkResult()
}

/** Push puis pull complet (design §7.4, §7.7). Utilisé à l'ouverture et toutes les 6 h. */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val coordinator: SyncCoordinator
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = coordinator.sync().toWorkResult()
}

/** Planification des workers de synchronisation (design §7.3, §7.7). */
@Singleton
class SyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {

    private val workManager get() = WorkManager.getInstance(context)

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Après une écriture locale. KEEP : un push déjà prévu ou en cours suffit. */
    fun requestPush() {
        val request = OneTimeWorkRequestBuilder<PushWorker>()
            .setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(PUSH_WORK, ExistingWorkPolicy.KEEP, request)
    }

    /** Sync complet (ouverture de l'app, connexion). */
    fun requestSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.KEEP, request)
    }

    /** Sync toutes les 6 h, réseau disponible et batterie correcte (maintient aussi le projet actif). */
    fun schedulePeriodic() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIODIC_HOURS, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Déconnexion : plus aucun envoi ni pull planifié. */
    fun cancelAll() {
        workManager.cancelUniqueWork(PUSH_WORK)
        workManager.cancelUniqueWork(SYNC_WORK)
        workManager.cancelUniqueWork(PERIODIC_WORK)
    }

    companion object {
        const val PUSH_WORK = "push"
        const val SYNC_WORK = "sync"
        const val PERIODIC_WORK = "periodic-sync"
        private const val BACKOFF_SECONDS = 30L
        private const val PERIODIC_HOURS = 6L
    }
}
