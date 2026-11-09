package com.smartrecipes.mobile.ai

import android.content.Context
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
class AiMode @Inject constructor(@ApplicationContext context: Context, auth: Auth) {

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
    val entitled: StateFlow<Boolean> = auth.sessionStatus
        .mapNotNull { status ->
            when (status) {
                is SessionStatus.Authenticated -> !GuestToken.isAnonymous(status.session.accessToken)
                is SessionStatus.NotAuthenticated -> false
                else -> null
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, isAccount(auth))

    val heavyAiTask: StateFlow<Boolean> = combine(wanted, entitled) { on, account -> on && account }
        .stateIn(scope, SharingStarted.Eagerly, wanted.value && isAccount(auth))

    /**
     * Valeur sûre hors écran (tâches en arrière-plan) : au démarrage à froid, supabase-kt relit la
     * session de façon asynchrone ; on l'attend (5 s au plus) avant de répondre, sinon un compte
     * connecté passerait pour un invité (revue du 2026-11-08).
     */
    suspend fun heavyAiNow(): Boolean {
        withTimeoutOrNull(SESSION_WAIT_MS) { authRef.sessionStatus.first { it !is SessionStatus.Initializing } }
        return wanted.value && isAccount(authRef)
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
