package com.smartrecipes.shared.wearauth

/**
 * Machine à états de l'authentification de la montre (design §9.2), pure et testée unitairement.
 * Les effets de bord (envoi MessageClient, redeem, verifyOtp) sont décidés par l'appelant d'après
 * l'[WatchAuthState] courant ; ce réducteur ne fait que calculer l'état suivant.
 */
object WatchAuthManager {

    /** Nombre maximal d'échanges (code expiré/rejeté) par cycle (H7, §9.2). */
    const val MAX_REDEEM_ATTEMPTS = 3

    /** États de la machine (design §9.2). */
    sealed interface WatchAuthState {
        val redeemAttempts: Int

        data class Checking(override val redeemAttempts: Int = 0) : WatchAuthState
        data class Requesting(override val redeemAttempts: Int = 0) : WatchAuthState
        data class WaitingPhone(override val redeemAttempts: Int = 0) : WatchAuthState
        data class Redeeming(override val redeemAttempts: Int) : WatchAuthState
        data class SignedIn(override val redeemAttempts: Int = 0) : WatchAuthState
        data class SignedOut(override val redeemAttempts: Int = 0) : WatchAuthState

        // États d'attente non connectés (écran sans saisie).
        data class PhoneAbsent(override val redeemAttempts: Int = 0) : WatchAuthState
        data class AppNotInstalled(override val redeemAttempts: Int = 0) : WatchAuthState
        data class NotSignedInOnPhone(override val redeemAttempts: Int = 0) : WatchAuthState
        data class TimedOut(override val redeemAttempts: Int = 0) : WatchAuthState
        data class PhoneError(override val redeemAttempts: Int = 0, val retryAfterS: Int? = null) : WatchAuthState
        data class RetryExhausted(override val redeemAttempts: Int = 0) : WatchAuthState
        data class WatchOffline(override val redeemAttempts: Int) : WatchAuthState
    }

    /** Événements d'entrée de la machine (design §9.2). */
    sealed interface WatchAuthEvent {
        data object SessionValid : WatchAuthEvent
        data object NoSession : WatchAuthEvent
        data object NoNodeConnected : WatchAuthEvent
        data object NodeWithoutCapability : WatchAuthEvent
        data object RequestSent : WatchAuthEvent
        data class TokenOk(val code: String, val expiresAtMillis: Long) : WatchAuthEvent
        data object TokenNotSignedIn : WatchAuthEvent
        data class TokenError(val status: AuthTokenStatus, val retryAfterS: Int?) : WatchAuthEvent
        data object WaitTimedOut : WatchAuthEvent
        data object RedeemSucceeded : WatchAuthEvent
        data object CodeInvalid : WatchAuthEvent
        data object WatchOfflineDetected : WatchAuthEvent
        data object Retry : WatchAuthEvent
        data object Logout : WatchAuthEvent
    }

    val initial: WatchAuthState = WatchAuthState.Checking()

    /** Calcule l'état suivant. Transitions non prévues → état inchangé. */
    fun reduce(state: WatchAuthState, event: WatchAuthEvent): WatchAuthState {
        // Logout est accepté depuis n'importe quel état connecté.
        if (event is WatchAuthEvent.Logout) {
            return if (state is WatchAuthState.SignedIn) WatchAuthState.SignedOut() else state
        }
        return when (state) {
            is WatchAuthState.Checking -> when (event) {
                WatchAuthEvent.SessionValid -> WatchAuthState.SignedIn()
                WatchAuthEvent.NoSession -> WatchAuthState.Requesting()
                else -> state
            }

            is WatchAuthState.Requesting -> when (event) {
                WatchAuthEvent.NoNodeConnected -> WatchAuthState.PhoneAbsent()
                WatchAuthEvent.NodeWithoutCapability -> WatchAuthState.AppNotInstalled()
                WatchAuthEvent.RequestSent -> WatchAuthState.WaitingPhone(state.redeemAttempts)
                else -> state
            }

            is WatchAuthState.WaitingPhone -> when (event) {
                is WatchAuthEvent.TokenOk -> WatchAuthState.Redeeming(state.redeemAttempts)
                WatchAuthEvent.TokenNotSignedIn -> WatchAuthState.NotSignedInOnPhone()
                is WatchAuthEvent.TokenError -> WatchAuthState.PhoneError(retryAfterS = event.retryAfterS)
                WatchAuthEvent.WaitTimedOut -> WatchAuthState.TimedOut()
                else -> state
            }

            is WatchAuthState.NotSignedInOnPhone -> when (event) {
                // Connexion automatique : un /auth/token OK reçu pendant l'attente passive.
                is WatchAuthEvent.TokenOk -> WatchAuthState.Redeeming(0)
                WatchAuthEvent.Retry -> WatchAuthState.Requesting()
                else -> state
            }

            is WatchAuthState.Redeeming -> when (event) {
                WatchAuthEvent.RedeemSucceeded -> WatchAuthState.SignedIn()
                WatchAuthEvent.CodeInvalid ->
                    if (state.redeemAttempts + 1 >= MAX_REDEEM_ATTEMPTS) {
                        WatchAuthState.RetryExhausted()
                    } else {
                        WatchAuthState.Requesting(state.redeemAttempts + 1)
                    }
                WatchAuthEvent.WatchOfflineDetected -> WatchAuthState.WatchOffline(state.redeemAttempts)
                else -> state
            }

            // États d'erreur / d'attente : « Réessayer » relance un cycle (compteur réinitialisé).
            is WatchAuthState.PhoneAbsent,
            is WatchAuthState.AppNotInstalled,
            is WatchAuthState.TimedOut,
            is WatchAuthState.PhoneError,
            is WatchAuthState.RetryExhausted,
            is WatchAuthState.WatchOffline,
            -> when (event) {
                WatchAuthEvent.Retry -> WatchAuthState.Requesting()
                // Un /auth/token OK non sollicité relance directement l'échange (connexion auto).
                is WatchAuthEvent.TokenOk -> WatchAuthState.Redeeming(0)
                else -> state
            }

            is WatchAuthState.SignedIn -> when (event) {
                // En SignedIn, un /auth/token reçu est ignoré (design §9.2).
                else -> state
            }

            is WatchAuthState.SignedOut -> when (event) {
                WatchAuthEvent.NoSession, WatchAuthEvent.Retry -> WatchAuthState.Requesting()
                else -> state
            }
        }
    }
}
