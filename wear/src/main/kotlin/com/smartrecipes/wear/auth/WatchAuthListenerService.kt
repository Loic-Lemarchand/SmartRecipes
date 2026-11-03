package com.smartrecipes.wear.auth

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearauth.AuthTokenMessage
import com.smartrecipes.shared.wearauth.WatchSession
import com.smartrecipes.shared.wearauth.WearAuthCodec
import com.smartrecipes.shared.wearauth.WearAuthPaths
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Messages du téléphone relayés à l'écran d'authentification s'il est ouvert. */
sealed interface PhoneAuthEvent {
    data class Token(val message: AuthTokenMessage) : PhoneAuthEvent
    data object Logout : PhoneAuthEvent
}

/** Bus en mémoire entre [WatchAuthListenerService] et l'UI (aucune persistance du code). */
@Singleton
class PhoneAuthEvents @Inject constructor() {
    private val _events = MutableSharedFlow<PhoneAuthEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<PhoneAuthEvent> = _events.asSharedFlow()

    fun emit(event: PhoneAuthEvent) {
        _events.tryEmit(event)
    }
}

/**
 * Reçoit `/auth/token` et `/auth/logout` du téléphone (design §9.1). Message mal formé ou chemin
 * inconnu → ignoré (`wear_msg_invalid`, sans contenu). `/auth/logout` efface la session même si
 * l'app n'est pas ouverte ; un `/auth/token` n'est exploité que si l'écran d'attente est ouvert
 * (sinon la montre redemande un code à l'ouverture).
 */
@AndroidEntryPoint
class WatchAuthListenerService : WearableListenerService() {

    @Inject lateinit var events: PhoneAuthEvents

    @Inject lateinit var watchSession: WatchSession

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            WearAuthPaths.TOKEN -> {
                val token = WearAuthCodec.decodeToken(messageEvent.data)
                if (token == null) AppLogger.warn("wear_msg_invalid") else events.emit(PhoneAuthEvent.Token(token))
            }
            WearAuthPaths.LOGOUT -> {
                if (WearAuthCodec.decodeLogout(messageEvent.data) == null) {
                    AppLogger.warn("wear_msg_invalid")
                    return
                }
                // onMessageReceived s'exécute hors du thread principal : attente bornée acceptable.
                runBlocking { withTimeoutOrNull(LOGOUT_TIMEOUT_MILLIS) { watchSession.signOutLocal() } }
                events.emit(PhoneAuthEvent.Logout)
            }
            else -> AppLogger.warn("wear_msg_invalid")
        }
    }

    private companion object {
        const val LOGOUT_TIMEOUT_MILLIS = 5_000L
    }
}
