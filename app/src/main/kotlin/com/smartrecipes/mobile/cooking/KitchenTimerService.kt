package com.smartrecipes.mobile.cooking

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.smartrecipes.mobile.MainActivity
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.kitchen.CookRecipeWorker
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Intents des boutons de notification (pause, +1 min, arrêt), traités par le service. */
internal object TimerActions {
    const val TOGGLE = "com.smartrecipes.timer.TOGGLE"
    const val ADD_MINUTE = "com.smartrecipes.timer.ADD_MINUTE"
    const val STOP = "com.smartrecipes.timer.STOP"
    const val EXTRA_TIMER_ID = "timer_id"

    fun pending(context: Context, action: String, timerId: String): PendingIntent = PendingIntent.getService(
        context,
        (action + timerId).hashCode(),
        Intent(context, KitchenTimerService::class.java).setAction(action).putExtra(EXTRA_TIMER_ID, timerId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Toucher une notification de minuteur : ouvrir la recette. */
    fun openRecipe(context: Context, recipeId: String): PendingIntent = PendingIntent.getActivity(
        context,
        recipeId.hashCode(),
        Intent(context, MainActivity::class.java)
            .putExtra(CookRecipeWorker.EXTRA_RECIPE_ID, recipeId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}

/** Alarme de fin de minuteur : notification prioritaire avec son d'alarme et vibration. */
@Singleton
class KitchenAlarms @Inject constructor(@ApplicationContext private val context: Context) {

    private val manager get() = context.getSystemService(NotificationManager::class.java)

    private fun ensureChannel() {
        val channel = NotificationChannel(
            ALARM_CHANNEL,
            context.getString(R.string.notif_channel_timer_alarm),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_timer_alarm_detail)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            )
        }
        manager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // POST_NOTIFICATIONS vérifiée ci-dessous avant tout envoi
    fun ring(timer: KitchenTimer) {
        if (!notificationsAllowed(context)) return
        ensureChannel()
        val notification = NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(
                context.getString(
                    R.string.timer_finished_title,
                    timer.label ?: context.getString(com.smartrecipes.shared.R.string.kitchen_step, timer.stepNumber)
                )
            )
            .setContentText(timer.recipeTitle)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(TimerActions.openRecipe(context, timer.recipeId))
            .addAction(
                0,
                context.getString(R.string.timer_add_minute),
                TimerActions.pending(context, TimerActions.ADD_MINUTE, timer.id)
            )
            .addAction(0, context.getString(R.string.stop), TimerActions.pending(context, TimerActions.STOP, timer.id))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(alarmId(timer.id), notification)
    }

    fun cancelAlarm(timerId: String) = NotificationManagerCompat.from(context).cancel(alarmId(timerId))

    private fun alarmId(timerId: String) = ALARM_ID_BASE + (timerId.hashCode() and 0xFFFF)

    companion object {
        const val ALARM_CHANNEL = "timer_alarm"
        private const val ALARM_ID_BASE = 40_000

        fun notificationsAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
}

/**
 * Service de premier plan des minuteurs (design §12.2, `specialUse`) : tant qu'un minuteur existe,
 * l'application reste en vie et une notification affiche le décompte du plus urgent (chronomètre
 * géré par le système), avec pause, +1 min et arrêt. S'arrête de lui-même quand il n'y a plus rien.
 */
@AndroidEntryPoint
class KitchenTimerService : Service() {

    @Inject lateinit var kitchen: CookingSessionManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                ONGOING_CHANNEL,
                getString(R.string.notif_channel_timers),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        ServiceCompat.startForeground(this, ONGOING_ID, build(kitchen.state.value), foregroundType())
        scope.launch {
            // Ne redessiner que quand les minuteurs changent (pas à chaque tic : le système décompte).
            kitchen.state.map { it.timers }.distinctUntilChanged().collect { timers ->
                if (timers.isEmpty()) {
                    ServiceCompat.stopForeground(this@KitchenTimerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    refresh()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(TimerActions.EXTRA_TIMER_ID)
        if (id != null) {
            when (intent.action) {
                TimerActions.TOGGLE -> kitchen.toggleTimer(id)
                TimerActions.ADD_MINUTE -> kitchen.addMinute(id)
                TimerActions.STOP -> kitchen.stopTimer(id)
            }
        }
        if (kitchen.state.value.timers.isEmpty()) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission") // sans la permission, la notification n'est simplement pas affichée
    private fun refresh() {
        if (!KitchenAlarms.notificationsAllowed(this)) return
        NotificationManagerCompat.from(this).notify(ONGOING_ID, build(kitchen.state.value))
    }

    private fun build(state: KitchenState): Notification {
        val now = System.currentTimeMillis()
        val timer = state.copy(now = now).mostUrgent
        val builder = NotificationCompat.Builder(this, ONGOING_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            // Écran verrouillé et « Live Update » d'Android 16 (2026-12-07) : le décompte reste
            // visible sans déverrouiller ; étape et titre de la recette n'ont rien de sensible.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setRequestPromotedOngoing(true)
        if (timer == null) return builder.setContentTitle(getString(R.string.timers)).build()

        val stepLabel = timer.label ?: getString(com.smartrecipes.shared.R.string.kitchen_step, timer.stepNumber)
        builder.setContentTitle("$stepLabel · ${timer.recipeTitle}")
            .setContentIntent(TimerActions.openRecipe(this, timer.recipeId))
        val others = state.timers.size - 1
        if (others > 0) builder.setSubText(resources.getQuantityString(R.plurals.timer_others, others, others))
        when {
            timer.finished(now) -> builder.setContentText(getString(R.string.timer_finished_short))
                .setShortCriticalText(getString(R.string.timer_done))
            timer.running -> builder.setUsesChronometer(true).setChronometerCountDown(true)
                .setWhen(timer.endsAtMillis!!).setShowWhen(true).setContentText(getString(R.string.timer_running))
            else -> builder.setContentText(
                getString(R.string.timer_paused_with, TimerMath.formatClock(timer.remainingSeconds(now)))
            ).setShortCriticalText(TimerMath.formatClock(timer.remainingSeconds(now)))
        }
        if (!timer.finished(now)) {
            builder.addAction(
                0,
                getString(if (timer.running) R.string.timer_pause_short else R.string.timer_resume),
                TimerActions.pending(this, TimerActions.TOGGLE, timer.id)
            )
        }
        return builder
            .addAction(
                0,
                getString(R.string.timer_add_minute),
                TimerActions.pending(this, TimerActions.ADD_MINUTE, timer.id)
            )
            .addAction(0, getString(R.string.stop), TimerActions.pending(this, TimerActions.STOP, timer.id))
            .build()
    }

    private fun foregroundType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
    } else {
        0
    }

    private companion object {
        const val ONGOING_CHANNEL = "timers_ongoing"
        const val ONGOING_ID = 39_001
    }
}
