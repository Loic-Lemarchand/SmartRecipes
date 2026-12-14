package com.smartrecipes.mobile.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.smartrecipes.mobile.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Traite un `/auth/request` de la montre hors du [AuthRequestListenerService], que le système
 * peut détruire dès `onMessageReceived` terminé (design §9.1). Expedited ; les données d'entrée
 * ne contiennent que des identifiants techniques (jamais de code).
 */
@HiltWorker
class WatchAuthWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val coordinator: WatchAuthCoordinator
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val nodeId = inputData.getString(KEY_NODE_ID) ?: return Result.failure()
        coordinator.respondToRequest(nodeId, inputData.getString(KEY_REQUEST_ID))
        // La montre relance d'elle-même après 15 s sans réponse : pas de retry ici.
        return Result.success()
    }

    /** Requis pour l'exécution expedited avant Android 12 (service de premier plan). */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.notif_watch_sign_in),
                NotificationManager.IMPORTANCE_MIN
            )
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_watch_signing_in))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val KEY_NODE_ID = "node_id"
        private const val KEY_REQUEST_ID = "request_id"
        private const val CHANNEL_ID = "watch_auth"
        private const val NOTIFICATION_ID = 9_101

        fun enqueue(context: Context, nodeId: String, requestId: String?) {
            val request = OneTimeWorkRequestBuilder<WatchAuthWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf(KEY_NODE_ID to nodeId, KEY_REQUEST_ID to requestId))
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
