package com.smartrecipes.shared.config

import com.smartrecipes.shared.BuildConfig

/**
 * Configuration Supabase lue depuis [BuildConfig] (alimenté par local.properties).
 *
 * Les clés sont publiques (URL, clé anon, identifiant OAuth web). Aucune clé secrète
 * ne figure dans l'APK (design §2.5).
 */
data class SupabaseConfig(
    val url: String,
    val anonKey: String,
    val googleWebClientId: String,
) {
    /**
     * Vérifie que la configuration minimale est présente.
     *
     * @throws IllegalStateException si [url] ou [anonKey] est vide (clé absente de local.properties).
     */
    fun requireValid(): SupabaseConfig {
        check(url.isNotBlank()) { "SUPABASE_URL manquant : renseignez-le dans local.properties." }
        check(anonKey.isNotBlank()) { "SUPABASE_ANON_KEY manquant : renseignez-le dans local.properties." }
        return this
    }

    companion object {
        /** Construit la configuration à partir des champs générés dans [BuildConfig]. */
        fun fromBuildConfig(): SupabaseConfig = SupabaseConfig(
            url = BuildConfig.SUPABASE_URL,
            anonKey = BuildConfig.SUPABASE_ANON_KEY,
            googleWebClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID,
        )
    }
}
