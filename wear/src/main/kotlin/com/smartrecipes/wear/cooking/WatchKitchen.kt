package com.smartrecipes.wear.cooking

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import com.smartrecipes.shared.data.sync.PulledTables
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import com.smartrecipes.shared.kitchen.KitchenDataLayerBridge
import com.smartrecipes.shared.kitchen.KitchenEffects
import com.smartrecipes.shared.kitchen.KitchenEngine
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.wear.MainActivity
import com.smartrecipes.wear.R
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/**
 * Effets montre (design §12.2) : vibration répétée toutes les 5 s pendant 60 s au plus à la fin
 * d'un minuteur, notification d'échéance, service de premier plan tant que des minuteurs tournent.
 */
@Singleton
class WatchKitchenEffects @Inject constructor(
    @ApplicationContext private val context: Context
) : KitchenEffects {

    private val handler = Handler(Looper.getMainLooper())
    private val ringing = mutableSetOf<String>()
    private val vibrator: Vibrator
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val wakeLock by lazy {
        context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "faitout:timer-alarm")
            .apply { setReferenceCounted(false) }
    }

    override fun ring(timer: KitchenTimer) {
        handler.post {
            ringing += timer.id
            // Écran éteint, le processeur s'endormirait entre deux vibrations.
            wakeLock.acquire(MAX_RING_MILLIS)
            ensureChannels(context)
            notify(timer)
            vibrate(timer.id, startedAt = System.currentTimeMillis())
        }
    }

    override fun cancelAlarm(timerId: String) {
        handler.post {
            ringing -= timerId
            notifications.cancel(timerId.hashCode())
            if (ringing.isEmpty()) {
                vibrator.cancel()
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
    }

    override fun onTimersActive() {
        ContextCompat.startForegroundService(context, Intent(context, WatchTimerService::class.java))
    }

    private fun vibrate(timerId: String, startedAt: Long) {
        if (timerId !in ringing) return
        if (System.currentTimeMillis() - startedAt > MAX_RING_MILLIS) {
            ringing -= timerId
            return
        }
        vibrator.vibrate(VibrationEffect.createWaveform(PATTERN, -1))
        handler.postDelayed({ vibrate(timerId, startedAt) }, REPEAT_MILLIS)
    }

    private fun notify(timer: KitchenTimer) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val notification = NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_faitout)
            .setContentTitle(context.getString(R.string.watch_timer_finished))
            .setContentText(
                "${timer.recipeTitle} · " +
                    (timer.label ?: context.getString(com.smartrecipes.shared.R.string.kitchen_step, timer.stepNumber))
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            // Montre en veille : l'alarme s'ouvre d'elle-même en plein écran (TimerAlert).
            .apply { if (!WatchCookingNotifier.appVisible.value) setFullScreenIntent(openApp(context), true) }
            .build()
        notifications.notify(timer.id.hashCode(), notification)
    }

    companion object {
        const val ALARM_CHANNEL = "timer_alarm"
        const val ONGOING_CHANNEL = "timers"
        private val PATTERN = longArrayOf(0, 500, 250, 500, 250, 500)
        private const val REPEAT_MILLIS = 5_000L
        private const val MAX_RING_MILLIS = 60_000L

        fun ensureChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    ALARM_CHANNEL,
                    context.getString(R.string.watch_channel_alarm),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    ONGOING_CHANNEL,
                    context.getString(R.string.watch_timers_running),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

        fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}

/** Cuisine de la montre : même moteur que le téléphone, état partagé par [KitchenDataLayerBridge]. */
@Singleton
class WatchKitchen @Inject constructor(
    updateCookingProgress: UpdateCookingProgress,
    markCooked: MarkCooked,
    effects: WatchKitchenEffects
) : KitchenEngine(updateCookingProgress, markCooked, effects, displayTicks = false)

/**
 * Garde l'application en vie tant que des minuteurs tournent (sinon le système la tue et
 * l'alarme ne vibre pas) ; s'arrête seul quand il n'en reste plus. Une alarme système réveille la
 * montre à la prochaine échéance (2026-12-21) : écran éteint, le processeur dort et l'attente du
 * moteur s'arrête avec lui. L'activité en cours affiche le décompte sur le cadran.
 */
@AndroidEntryPoint
class WatchTimerService : Service() {

    @Inject lateinit var kitchen: WatchKitchen

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val onDeadline = AlarmManager.OnAlarmListener {
        kitchen.checkTimers()
        scheduleDeadline()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        WatchKitchenEffects.ensureChannels(this)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            ongoing(kitchen.state.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        scope.launch {
            // `now` avance à chaque échéance : la notification passe alors au minuteur suivant.
            kitchen.state.distinctUntilChangedBy { it.timers to it.now }.collect { state ->
                scheduleDeadline()
                if (state.timers.isEmpty()) {
                    ServiceCompat.stopForeground(this@WatchTimerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, ongoing(state))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    /** Alarme exacte liée au service : aucune autorisation particulière à demander. */
    private fun scheduleDeadline() {
        alarms.cancel(onDeadline)
        val deadline = kitchen.nextDeadlineMillis() ?: return
        alarms.setExact(AlarmManager.RTC_WAKEUP, deadline, "faitout:timer", onDeadline, null)
    }

    override fun onDestroy() {
        alarms.cancel(onDeadline)
        scope.cancel()
        super.onDestroy()
    }

    private fun ongoing(state: KitchenState): Notification {
        val count = state.timers.size
        val now = System.currentTimeMillis()
        val open = WatchKitchenEffects.openApp(this)
        val builder = NotificationCompat.Builder(this, WatchKitchenEffects.ONGOING_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_faitout)
            .setContentTitle("Faitout")
            .setContentText(resources.getQuantityString(R.plurals.watch_timers_running_count, count, count))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        val endsAt = state.timers.filter { !it.finished(now) }.mapNotNull { it.endsAtMillis }.minOrNull()
        val label = getString(R.string.watch_timer_status)
        val status = if (endsAt == null) {
            Status.Builder().addTemplate(label).build()
        } else {
            // Heure de fin dans l'horloge du système : le cadran décompte seul.
            Status.Builder()
                .addTemplate("$label #time#")
                .addPart("time", Status.TimerPart(SystemClock.elapsedRealtime() + endsAt - now))
                .build()
        }
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_stat_faitout)
            .setTouchIntent(open)
            .setStatus(status)
            .build()
            .apply(applicationContext)
        return builder.build()
    }

    private companion object {
        const val NOTIFICATION_ID = 4_201
    }
}

/** Cuisine publiée par le téléphone (`/kitchen/state`) : adoptée si elle est plus récente. */
@AndroidEntryPoint
class WatchKitchenListenerService : WearableListenerService() {

    @Inject lateinit var bridge: KitchenDataLayerBridge

    override fun onCreate() {
        super.onCreate()
        bridge.start()
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) = bridge.onDataChanged(dataEvents)
}

@Module
@InstallIn(SingletonComponent::class)
object WatchKitchenModule {

    @Provides
    @Singleton
    fun provideKitchenBridge(@ApplicationContext context: Context, kitchen: WatchKitchen): KitchenDataLayerBridge =
        KitchenDataLayerBridge(context, kitchen)

    /**
     * La montre ne tire que ce qu'elle affiche ou écrit (design §12.3) : ni préférences, ni
     * profil, ni appareils connectés.
     */
    @Provides
    @Singleton
    fun providePulledTables(): PulledTables = PulledTables(
        listOf(
            SyncTable.RECIPES,
            SyncTable.INGREDIENTS,
            SyncTable.STEPS,
            SyncTable.COLLECTIONS,
            SyncTable.COLLECTION_RECIPES,
            SyncTable.SHOPPING_LISTS,
            SyncTable.SHOPPING_ITEMS,
            SyncTable.USER_RECIPE_STATE,
            SyncTable.COOK_EVENTS
        )
    )
}
