package com.smartrecipes.mobile.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.config.SupabaseConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'écran de connexion (UDF, design §2.2). */
data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val canSubmit: Boolean = false,
    val errorMessageKey: LoginError? = null,
    /** Identifiant OAuth Web présent dans la configuration : le bouton Google est proposé. */
    val googleAvailable: Boolean = false,
    /** Fenêtre « Mot de passe oublié » ouverte (null : fermée). */
    val reset: PasswordReset? = null,
    /** E-mail de réinitialisation envoyé : message d'information sous le formulaire. */
    val resetSent: Boolean = false,
    /** Compte créé, adresse à confirmer : e-mail envoyé à [confirmationEmail] (validation obligatoire). */
    val confirmationEmail: String? = null
)

/** État de la fenêtre « Mot de passe oublié » (N15). */
data class PasswordReset(val sending: Boolean = false, val invalidEmail: Boolean = false, val failed: Boolean = false)

/** Erreurs affichées à l'écran (messages génériques, design §8). */
enum class LoginError {
    INVALID_CREDENTIALS,
    SIGN_UP_INFO,
    GUEST_DATA_UNSAVED,
    GUEST_MERGE_FAILED,
    NO_GOOGLE_ACCOUNT,
    GOOGLE_FAILED,
    EMAIL_NOT_CONFIRMED,
    ACCOUNT_EXISTS,

    /** Adresse d'un compte créé avec Google, sans mot de passe (connexion ou création par e-mail). */
    GOOGLE_ACCOUNT,
    GENERIC
}

/** Événements de l'écran de connexion. */
sealed interface LoginEvent {
    data class EmailChanged(val value: String) : LoginEvent
    data class PasswordChanged(val value: String) : LoginEvent
    data object SubmitSignIn : LoginEvent
    data object SubmitSignUp : LoginEvent

    /** La fenêtre de choix du compte Google s'ouvre (bouton désactivé le temps de la réponse). */
    data object GoogleStarted : LoginEvent

    /** Réponse de Credential Manager (voir [GoogleSignInClient]). */
    data class GoogleResult(val outcome: GoogleSignInOutcome) : LoginEvent

    /** « Mot de passe oublié ? » : ouvre ou ferme la fenêtre, envoie l'e-mail à [email]. */
    data object ResetOpened : LoginEvent
    data object ResetDismissed : LoginEvent
    data class SendReset(val email: String) : LoginEvent
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepositoryImpl,
    config: SupabaseConfig
) : ViewModel() {

    /** Identifiant OAuth Web, public (design §2.5) : `serverClientId` de la demande Google. */
    val googleWebClientId: String = config.googleWebClientId

    private val _state = MutableStateFlow(LoginUiState(googleAvailable = googleWebClientId.isNotBlank()))
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun onEvent(event: LoginEvent) {
        when (event) {
            is LoginEvent.EmailChanged -> update(email = event.value)
            is LoginEvent.PasswordChanged -> update(password = event.value)
            LoginEvent.SubmitSignIn -> submit(signUp = false)
            LoginEvent.SubmitSignUp -> submit(signUp = true)
            LoginEvent.GoogleStarted -> _state.update { it.copy(isSubmitting = true, errorMessageKey = null) }
            is LoginEvent.GoogleResult -> onGoogle(event.outcome)
            LoginEvent.ResetOpened -> _state.update { it.copy(reset = PasswordReset(), resetSent = false) }
            LoginEvent.ResetDismissed -> _state.update { it.copy(reset = null) }
            is LoginEvent.SendReset -> sendReset(event.email)
        }
    }

    /**
     * Envoie l'e-mail de réinitialisation. Même message qu'il existe un compte ou non (pas de
     * découverte des adresses inscrites) ; un échec réseau ou la limite d'envoi garde la fenêtre ouverte.
     */
    private fun sendReset(email: String) {
        if (!CredentialValidator.isValidEmail(email)) {
            _state.update { it.copy(reset = PasswordReset(invalidEmail = true)) }
            return
        }
        _state.update { it.copy(reset = PasswordReset(sending = true)) }
        viewModelScope.launch {
            val result = runCatching { authRepository.resetPassword(email) }
            _state.update {
                if (result.isSuccess) {
                    it.copy(reset = null, resetSent = true, errorMessageKey = null)
                } else {
                    it.copy(reset = PasswordReset(failed = true))
                }
            }
        }
    }

    private fun update(email: String = _state.value.email, password: String = _state.value.password) {
        _state.update {
            it.copy(
                email = email,
                password = password,
                canSubmit = CredentialValidator.canSubmit(email, password),
                errorMessageKey = null
            )
        }
    }

    private fun onGoogle(outcome: GoogleSignInOutcome) {
        when (outcome) {
            // Fenêtre fermée : retour silencieux (design §8).
            GoogleSignInOutcome.Cancelled -> _state.update { it.copy(isSubmitting = false) }
            GoogleSignInOutcome.NoAccount ->
                _state.update { it.copy(isSubmitting = false, errorMessageKey = LoginError.NO_GOOGLE_ACCOUNT) }
            GoogleSignInOutcome.Failed ->
                _state.update { it.copy(isSubmitting = false, errorMessageKey = LoginError.GOOGLE_FAILED) }
            is GoogleSignInOutcome.Success -> {
                _state.update { it.copy(isSubmitting = true, errorMessageKey = null) }
                viewModelScope.launch {
                    val result = runCatching { authRepository.signInWithGoogle(outcome.idToken, outcome.rawNonce) }
                    val error = errorOf(result, LoginError.GOOGLE_FAILED)
                    _state.update { it.copy(isSubmitting = false, errorMessageKey = error) }
                }
            }
        }
    }

    private fun submit(signUp: Boolean) {
        val s = _state.value
        if (!CredentialValidator.canSubmit(s.email, s.password)) {
            _state.update { it.copy(errorMessageKey = LoginError.INVALID_CREDENTIALS) }
            return
        }
        _state.update { it.copy(isSubmitting = true, errorMessageKey = null, confirmationEmail = null) }
        viewModelScope.launch {
            val email = s.email.trim()
            val result = runCatching {
                if (signUp) {
                    authRepository.signUpWithEmail(email, s.password)
                } else {
                    authRepository.signInWithEmail(email, s.password)
                    SignUpOutcome.SIGNED_IN
                }
            }
            val fallback = if (signUp) LoginError.SIGN_UP_INFO else LoginError.INVALID_CREDENTIALS
            val outcome = result.getOrNull()
            _state.update {
                it.copy(
                    isSubmitting = false,
                    // Adresse déjà inscrite (par mot de passe ou avec Google) : un seul compte par adresse,
                    // l'écran renvoie vers la connexion au lieu d'annoncer un e-mail qui ne partira pas.
                    errorMessageKey = when (outcome) {
                        SignUpOutcome.ALREADY_REGISTERED -> LoginError.ACCOUNT_EXISTS
                        SignUpOutcome.REGISTERED_WITH_GOOGLE -> LoginError.GOOGLE_ACCOUNT
                        else -> errorOf(result.map { }, fallback)
                    },
                    confirmationEmail = email.takeIf { outcome == SignUpOutcome.CONFIRMATION_SENT }
                )
            }
        }
    }

    /** Message générique : jamais de détail serveur (§8). */
    private fun errorOf(result: Result<Unit>, fallback: LoginError): LoginError? = when {
        result.isSuccess -> null
        // Recettes de l'invité pas encore envoyées : connexion refusée, rien n'est perdu.
        result.exceptionOrNull() is GuestDataNotSavedException -> LoginError.GUEST_DATA_UNSAVED
        result.exceptionOrNull() is GuestMergeFailedException -> LoginError.GUEST_MERGE_FAILED
        result.exceptionOrNull() is GoogleOnlyAccountException -> LoginError.GOOGLE_ACCOUNT
        // Connexion avant d'avoir cliqué le lien de l'e-mail de validation.
        (result.exceptionOrNull() as? AuthRestException)?.errorCode == AuthErrorCode.EmailNotConfirmed ->
            LoginError.EMAIL_NOT_CONFIRMED
        else -> fallback
    }
}
