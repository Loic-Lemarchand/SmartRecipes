package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.config.SupabaseConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage

/**
 * Construit le [SupabaseClient] de l'application (design §2.5, §8). Auth avec rafraîchissement
 * automatique et un [SessionManager] chiffré (identique téléphone/montre). Les plugins de
 * journalisation restent désactivés (aucun token ni contenu journalisé, §2.6).
 */
object SupabaseClientFactory {

    fun create(
        config: SupabaseConfig,
        sessionManager: SessionManager,
    ): SupabaseClient {
        config.requireValid()
        return createSupabaseClient(
            supabaseUrl = normalizeUrl(config.url),
            supabaseKey = config.anonKey,
        ) {
            install(Auth) {
                autoLoadFromStorage = true
                autoSaveToStorage = true
                alwaysAutoRefresh = true
                this.sessionManager = sessionManager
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
     * ce qui tolère un collage accidentel de chemin (« …/sup »).
     */
    internal fun normalizeUrl(raw: String): String =
        raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
            .substringBefore('/')
}
