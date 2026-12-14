package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.config.SupabaseConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * Construit le [SupabaseClient] de l'application (design §2.5, §8). Auth avec rafraîchissement
 * automatique et un [SessionManager] chiffré (identique téléphone/montre). Les plugins de
 * journalisation restent désactivés (aucun token ni contenu journalisé, §2.6).
 */
object SupabaseClientFactory {

    /** Couvre les essais successifs de parse-recipe (40 s au plus côté serveur) et la découverte des modèles. */
    private val REQUEST_TIMEOUT = 60.seconds

    fun create(config: SupabaseConfig, sessionManager: SessionManager): SupabaseClient {
        config.requireValid()
        return createSupabaseClient(
            supabaseUrl = normalizeUrl(config.url),
            supabaseKey = config.anonKey
        ) {
            // 10 s par défaut : trop court pour parse-recipe (repli de modèle Gemini côté serveur).
            requestTimeout = REQUEST_TIMEOUT
            // OkHttp coupe aussi une réponse muette après 10 s (délai de lecture) : même plafond.
            httpEngine = OkHttp.create {
                config { readTimeout(REQUEST_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS) }
            }
            install(Auth) {
                autoLoadFromStorage = true
                autoSaveToStorage = true
                alwaysAutoRefresh = true
                // Par défaut, supabase-kt remet la session « en chargement » dès que l'application
                // passe en arrière-plan (jusqu'au retour au premier plan) : une cuisson par l'IA, une
                // synchronisation ou un partage traités à ce moment-là partaient sans utilisateur
                // (« Unauthorized », cuisson ratée). La session reste donc chargée ; le
                // rafraîchissement automatique continue tant que le processus vit.
                enableLifecycleCallbacks = false
                this.sessionManager = sessionManager
                // Sans valeur, supabase-kt crée un cache PKCE sur multiplatform-settings, qui dépend
                // de l'initialiseur androidx.startup. Aucun flux PKCE ici (jeton Google, e-mail, OTP).
                codeVerifierCache = MemoryCodeVerifierCache()
            }
            install(Postgrest)
            install(Storage)
            install(Realtime)
            install(Functions)
        }
    }

    /**
     * supabase-kt attend l'HÔTE seul (sans schéma, sans « / » final, sans chemin). Le tableau de
     * bord fournit « https://xxx.supabase.co ». On ne conserve que l'hôte (et le port éventuel),
     * ce qui tolère un collage accidentel de chemin (« …/sup »). Exception : un `http://` explicite
     * est gardé (pile locale de débogage, `http://localhost:55321`) ; supabase-kt désactive alors HTTPS.
     */
    internal fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        val host = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
            .substringBefore('/')
        return if (trimmed.startsWith("http://")) "http://$host" else host
    }
}
