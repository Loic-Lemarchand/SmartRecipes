package com.smartrecipes.shared.data.auth

import io.github.jan.supabase.auth.Auth
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Fournit l'id de l'utilisateur connecté (design §8). Abstrait pour la testabilité. */
interface CurrentUserProvider {
    /** Id de l'utilisateur courant, ou null si non connecté. */
    fun currentUserId(): UUID?

    /**
     * Invité : utilisateur anonyme créé au premier lancement (application utilisable sans compte,
     * 2026-11-07). Publier, noter, la montre et la synchronisation entre appareils demandent un compte.
     */
    fun isGuest(): Boolean = false
}

/** Implémentation basée sur la session supabase-kt courante. */
class SupabaseCurrentUserProvider(private val auth: Auth) : CurrentUserProvider {
    override fun currentUserId(): UUID? =
        auth.currentUserOrNull()?.id?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    override fun isGuest(): Boolean = GuestToken.isAnonymous(auth.currentAccessTokenOrNull())
}

/**
 * supabase-kt 3.1 n'expose pas `is_anonymous` sur l'utilisateur : la source sûre est le jeton
 * d'accès (JWT signé par Supabase), dont la charge utile porte ce claim.
 */
object GuestToken {
    private val json = Json { ignoreUnknownKeys = true }

    fun isAnonymous(accessToken: String?): Boolean {
        val payload = accessToken?.split('.')?.getOrNull(1) ?: return false
        return runCatching {
            val padded = payload.padEnd((payload.length + 3) / 4 * 4, '=')
            val text = String(Base64.getUrlDecoder().decode(padded))
            json.parseToJsonElement(text).jsonObject["is_anonymous"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)
    }
}
