package com.smartrecipes.wear.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.wearauth.AuthTokenStatus
import com.smartrecipes.shared.wearauth.WatchAuthManager
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthEvent
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Résultat de l'échange d'un code contre une session (design §9.3). */
sealed interface RedeemOutcome {
    data object Success : RedeemOutcome
    data object CodeInvalid : RedeemOutcome
    data object WatchOffline : RedeemOutcome
}

/** Abstraction d'envoi Data Layer vers le téléphone (design §9.1). Implémentée avec MessageClient. */
interface PhoneMessenger {
    /** Vrai si un nœud téléphone avec la capacité smartrecipes_phone est joignable. */
    suspend fun phoneCapabilityState(): PhoneReachability

    /** Envoie une demande de connexion `/auth/request`. Renvoie vrai si l'envoi a réussi. */
    suspend fun sendAuthRequest(deviceName: String): Boolean
}

/** État de joignabilité du téléphone (design §9.2). */
enum class PhoneReachability { REACHABLE, NO_NODE, NODE_WITHOUT_CAPABILITY }

/** Échange un code reçu contre une session de la montre (redeem + verifyOtp + register), design §9.3. */
interface CodeRedeemer {
    suspend fun redeem(code: String): RedeemOutcome
}

/**
 * Pilote la machine à états [WatchAuthManager] (design §9.2). Les transitions sont pures ; ce
 * ViewModel exécute les effets de bord selon l'état atteint : envoi de la demande (après 1 s pour
 * une relance automatique), délai de 15 s en attente du téléphone, échange du code, et retour
 * en `Requesting` après une déconnexion.
 */
class WatchAuthViewModel(
    private val messenger: PhoneMessenger,
    private val redeemer: CodeRedeemer,
    private val deviceName: String,
    private val hasValidSession: suspend () -> Boolean,
    private val waitTimeoutMillis: Long = WAIT_TIMEOUT_MILLIS,
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
) : ViewModel() {

    private val _state = MutableStateFlow<WatchAuthState>(WatchAuthManager.initial)
    val state: StateFlow<WatchAuthState> = _state.asStateFlow()

    private var lastCode: String? = null
    private var timeoutJob: Job? = null

    private var started = false

    /** Point d'entrée (idempotent) : vérifie la session puis démarre le flux si nécessaire. */
    fun start() {
        if (started) return
        started = true
        viewModelScope.launch {
            dispatch(if (hasValidSession()) WatchAuthEvent.SessionValid else WatchAuthEvent.NoSession)
        }
    }

    /** Action « Réessayer » d'un écran d'attente. */
    fun retry() = dispatch(WatchAuthEvent.Retry)

    /**
     * Le téléphone est devenu joignable (CapabilityClient, §9.2) : relance depuis les états où
     * il manquait. Sans effet ailleurs.
     */
    fun onPhoneReachable() {
        val s = _state.value
        if (s is WatchAuthState.PhoneAbsent || s is WatchAuthState.AppNotInstalled) dispatch(WatchAuthEvent.Retry)
    }

    /** Réception d'un message `/auth/token` (sollicité ou non). */
    fun onTokenReceived(status: AuthTokenStatus, code: String?, expiresAt: Long?, retryAfterS: Int?) {
        when (status) {
            AuthTokenStatus.OK -> if (code != null) {
                if (_state.value !is WatchAuthState.SignedIn) lastCode = code
                dispatch(WatchAuthEvent.TokenOk(code, expiresAt ?: 0L))
            }
            AuthTokenStatus.NOT_SIGNED_IN -> dispatch(WatchAuthEvent.TokenNotSignedIn)
            else -> dispatch(WatchAuthEvent.TokenError(status, retryAfterS))
        }
    }

    /** Réception d'un message `/auth/logout` (l'effacement local est fait par le service). */
    fun onLogout() = dispatch(WatchAuthEvent.Logout)

    /** Mémorise le code pour l'échange déclenché par l'entrée en Redeeming. */
    fun rememberCode(code: String) {
        lastCode = code
    }

    private fun dispatch(event: WatchAuthEvent) {
        val previous = _state.value
        val next = WatchAuthManager.reduce(previous, event)
        if (next == previous) return
        _state.value = next
        if (previous is WatchAuthState.WaitingPhone) timeoutJob?.cancel()
        runEffects(next)
    }

    /** Exécute l'effet de bord associé à un nouvel état (design §9.2, §9.3). */
    private fun runEffects(next: WatchAuthState) {
        when (next) {
            is WatchAuthState.Requesting -> viewModelScope.launch {
                // Relance automatique après un code rejeté : espacée de 1 s (H7).
                if (next.redeemAttempts > 0) delay(retryDelayMillis)
                if (_state.value === next) performRequest()
            }
            is WatchAuthState.WaitingPhone -> timeoutJob = viewModelScope.launch {
                delay(waitTimeoutMillis)
                if (_state.value === next) dispatch(WatchAuthEvent.WaitTimedOut)
            }
            is WatchAuthState.Redeeming -> viewModelScope.launch { performRedeem() }
            is WatchAuthState.SignedOut -> dispatch(WatchAuthEvent.Retry)
            else -> Unit
        }
    }

    private suspend fun performRequest() {
        when (messenger.phoneCapabilityState()) {
            PhoneReachability.NO_NODE -> dispatch(WatchAuthEvent.NoNodeConnected)
            PhoneReachability.NODE_WITHOUT_CAPABILITY -> dispatch(WatchAuthEvent.NodeWithoutCapability)
            PhoneReachability.REACHABLE ->
                if (messenger.sendAuthRequest(deviceName)) {
                    dispatch(WatchAuthEvent.RequestSent)
                } else {
                    dispatch(WatchAuthEvent.NoNodeConnected)
                }
        }
    }

    private suspend fun performRedeem() {
        val code = lastCode ?: return
        lastCode = null
        when (redeemer.redeem(code)) {
            RedeemOutcome.Success -> dispatch(WatchAuthEvent.RedeemSucceeded)
            RedeemOutcome.CodeInvalid -> dispatch(WatchAuthEvent.CodeInvalid)
            RedeemOutcome.WatchOffline -> dispatch(WatchAuthEvent.WatchOfflineDetected)
        }
    }

    companion object {
        /** Attente maximale d'un `/auth/token` (§9.2, Ex. 10.9). */
        const val WAIT_TIMEOUT_MILLIS = 15_000L

        /** Espacement des relances automatiques (§9.2, H7). */
        const val RETRY_DELAY_MILLIS = 1_000L
    }
}
