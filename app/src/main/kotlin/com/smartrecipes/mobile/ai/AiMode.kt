package com.smartrecipes.mobile.ai

import android.content.Context
import com.smartrecipes.mobile.premium.PremiumRepository
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.data.auth.GuestToken
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Mode IA avancée (`heavyAiTask`) : fonctions IA lourdes ajoutées par-dessus l'analyse des imports
 * (illustrations générées, assistant du mode cuisine, nutrition, étiquettes proposées, photo du
 * frigo, recette inventée). Deviendra l'offre payante. Les écrans masquent ces fonctions quand il
 * est désactivé.
 *
 * Sécurisé le 2026-11-08 (« je peux encore utiliser l'IA avancée une fois déconnecté ») : actif
 * seulement pour un COMPTE connecté ([entitled]), jamais pour un invité, quel que soit le réglage.
 * Le serveur refuse de toute façon ces fonctions à un invité (`recipe-ai`, AI_ADVANCED_ACCESS) :
 * l'interface ne fait que suivre.
 */
@Singleton
class AiMode @Inject constructor(
    @ApplicationContext context: Context,
    auth: Auth,
    private val premium: PremiumRepository
) {

    private val authRef = auth

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val wanted = MutableStateFlow(prefs.getBoolean(KEY_HEAVY, DEFAULT_HEAVY))

    /** Le réglage choisi par l'utilisateur (interrupteur du compte). */
    val wantedHeavyAi: StateFlow<Boolean> = wanted.asStateFlow()

    /**
     * Compte connecté (pas un invité). États transitoires (session relue, rafraîchissement impossible
     * hors ligne) ignorés : la dernière valeur connue est gardée.
     */
    private val account: StateFlow<Boolean> = auth.sessionStatus
        .mapNotNull { status ->
            when (status) {
                is SessionStatus.Authenticated -> !GuestToken.isAnonymous(status.session.accessToken)
                is SessionStatus.NotAuthenticated -> false
                else -> null
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, isAccount(auth))

    /**
     * Droit à l'IA avancée : un compte connecté ; avec l'offre payante ([FeatureFlags.PREMIUM_BILLING]),
     * un compte abonné à Faitout Premium (droit lu sur le serveur, administrateurs compris).
     */
    val entitled: StateFlow<Boolean> = combine(account, premium.status) { isAccount, status ->
        isAccount && (!FeatureFlags.PREMIUM_BILLING || status.premium)
    }.stateIn(scope, SharingStarted.Eagerly, isAccount(auth) && !FeatureFlags.PREMIUM_BILLING)

    /** Compte connecté sans droit, offre payante active : l'interrupteur mène à l'écran d'offre. */
    val canSubscribe: StateFlow<Boolean> = combine(account, entitled) { isAccount, ok ->
        FeatureFlags.PREMIUM_BILLING && isAccount && !ok
    }.stateIn(scope, SharingStarted.Eagerly, false)

    val heavyAiTask: StateFlow<Boolean> = combine(wanted, entitled) { on, ok -> on && ok }
        .stateIn(scope, SharingStarted.Eagerly, wanted.value && entitled.value)

    /**
     * Valeur sûre hors écran (tâches en arrière-plan) : au démarrage à froid, supabase-kt relit la
     * session de façon asynchrone ; on l'attend (5 s au plus) avant de répondre, sinon un compte
     * connecté passerait pour un invité (revue du 2026-11-08).
     */
    suspend fun heavyAiNow(): Boolean {
        withTimeoutOrNull(SESSION_WAIT_MS) { authRef.sessionStatus.first { it !is SessionStatus.Initializing } }
        if (!wanted.value || !isAccount(authRef)) return false
        // Offre payante : le droit est relu sur le serveur si l'application vient de démarrer.
        return !FeatureFlags.PREMIUM_BILLING || premium.status.value.premium || premium.refresh().premium
    }

    fun setHeavyAiTask(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HEAVY, enabled).apply()
        wanted.value = enabled
    }

    private fun isAccount(auth: Auth): Boolean =
        auth.currentSessionOrNull()?.let { !GuestToken.isAnonymous(it.accessToken) } ?: false

    companion object {
        const val DEFAULT_HEAVY = true
        private const val SESSION_WAIT_MS = 5_000L
        private const val PREFS = "ai_mode"
        private const val KEY_HEAVY = "heavy_ai_task"
    }
}
