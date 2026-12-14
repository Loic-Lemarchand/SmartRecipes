package com.smartrecipes.mobile.cooking

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import com.smartrecipes.shared.kitchen.KitchenEffects
import com.smartrecipes.shared.kitchen.KitchenEngine
import com.smartrecipes.shared.kitchen.KitchenTimer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Effets téléphone : alarme sonore de fin, service de premier plan tant que des minuteurs tournent. */
class PhoneKitchenEffects @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarms: KitchenAlarms
) : KitchenEffects {
    override fun ring(timer: KitchenTimer) = alarms.ring(timer)

    override fun cancelAlarm(timerId: String) = alarms.cancelAlarm(timerId)

    override fun onTimersActive() {
        ContextCompat.startForegroundService(context, Intent(context, KitchenTimerService::class.java))
    }
}

/**
 * Cuisine du téléphone (design §12.1, §12.2) : moteur partagé avec la montre ([KitchenEngine]),
 * qui garde recette, étape et minuteurs identiques sur les deux appareils.
 */
@Singleton
class CookingSessionManager @Inject constructor(
    updateCookingProgress: UpdateCookingProgress,
    markCooked: MarkCooked,
    effects: PhoneKitchenEffects
) : KitchenEngine(updateCookingProgress, markCooked, effects)
