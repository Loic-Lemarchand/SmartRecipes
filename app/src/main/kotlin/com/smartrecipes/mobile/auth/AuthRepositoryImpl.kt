package com.smartrecipes.mobile.auth

import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.shared.domain.repository.AuthRepository
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull

/**
 * Implémentation de l'authentification téléphone (design §8). Google via Credential Manager
 * (jeton d'identité + nonce fournis par la couche UI), e-mail/mot de passe, réinitialisation.
 * Aucun message destiné à l'utilisateur ne provient d'ici : l'UI mappe les erreurs.
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val auth: Auth,
    private val watchAuthCoordinator: WatchAuthCoordinator
) : AuthRepository {

    /**
     * Connecté ou non, sans les états transitoires : au retour au premier plan, supabase-kt peut
     * passer par `Initializing` (session relue) ou `RefreshFailure` (rafraîchissement impossible hors
     * ligne, la session reste valide localement). Les traduire par « déconnecté » renverrait
     * l'utilisateur à l'accueil à chaque retour dans l'application (appareil photo, galerie…).
     */
    override val isSignedIn: Flow<Boolean> = auth.sessionStatus
        .mapNotNull { status ->
            when (status) {
                is SessionStatus.Authenticated -> true
                is SessionStatus.NotAuthenticated -> false
                else -> null
            }
        }
        .distinctUntilChanged()

    /** [idToken] obtenu via Credential Manager, [rawNonce] = nonce brut dont le SHA-256 a été envoyé à Google. */
    override suspend fun signInWithGoogle(idToken: String) {
        auth.signInWith(IDToken) {
            this.idToken = idToken
            this.provider = Google
        }
    }

    suspend fun signInWithGoogle(idToken: String, rawNonce: String) {
        auth.signInWith(IDToken) {
            this.idToken = idToken
            this.provider = Google
            this.nonce = rawNonce
        }
    }

    override suspend fun signInWithEmail(email: String, password: String) {
        auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun signUpWithEmail(email: String, password: String) {
        auth.signUpWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun resetPassword(email: String) {
        auth.resetPasswordForEmail(email)
    }

    /**
     * Cas A (design §9.5) : révocation serveur des montres et `/auth/logout` AVANT la déconnexion
     * locale. Hors ligne, la révocation échoue mais la déconnexion locale a lieu quand même.
     */
    override suspend fun signOut() {
        watchAuthCoordinator.disconnectAllWatches()
        auth.signOut()
    }
}
