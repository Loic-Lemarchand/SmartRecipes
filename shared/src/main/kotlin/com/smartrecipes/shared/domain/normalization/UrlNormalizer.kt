package com.smartrecipes.shared.domain.normalization

import java.net.URI

/**
 * Normalise une URL pour la détection de doublons (design §10.2) :
 * schéma et hôte en minuscules ; `www.` et `m.` retirés ; fragment retiré ;
 * paramètres de suivi retirés (`utm_*`, `fbclid`, `gclid`, `igsh`, `igshid`, `si`, `ref`) ;
 * paramètres restants triés ; `/` final retiré.
 */
object UrlNormalizer {

    private val TRACKING_PARAMS = setOf("fbclid", "gclid", "igsh", "igshid", "si", "ref")
    private val ALLOWED_SCHEMES = setOf("http", "https")

    /** Renvoie la forme normalisée, ou null si l'URL est invalide ou n'est pas http(s). */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme !in ALLOWED_SCHEMES) return null

        var host = uri.host?.lowercase() ?: return null
        host = host.removePrefix("www.").removePrefix("m.")

        val port = if (uri.port != -1) ":${uri.port}" else ""
        val path = (uri.path ?: "").let { if (it.length > 1) it.trimEnd('/') else it }
        val query = normalizeQuery(uri.rawQuery)

        return buildString {
            append(scheme).append("://").append(host).append(port).append(path)
            if (query.isNotEmpty()) append("?").append(query)
        }
    }

    /** Indique si [raw] est une URL http(s) valide. */
    fun isValidHttpUrl(raw: String): Boolean = normalize(raw) != null

    private fun normalizeQuery(rawQuery: String?): String {
        if (rawQuery.isNullOrEmpty()) return ""
        return rawQuery.split("&")
            .filter { it.isNotEmpty() }
            .filterNot { param ->
                val key = param.substringBefore("=").lowercase()
                key.startsWith("utm_") || key in TRACKING_PARAMS
            }
            .sorted()
            .joinToString("&")
    }
}
