package com.smartrecipes.shared.data.auth

import io.github.jan.supabase.auth.Auth
import java.util.UUID

/** Fournit l'id de l'utilisateur connecté (design §8). Abstrait pour la testabilité. */
interface CurrentUserProvider {
    /** Id de l'utilisateur courant, ou null si non connecté. */
    fun currentUserId(): UUID?
}

/** Implémentation basée sur la session supabase-kt courante. */
class SupabaseCurrentUserProvider(private val auth: Auth) : CurrentUserProvider {
    override fun currentUserId(): UUID? =
        auth.currentUserOrNull()?.id?.let { runCatching { UUID.fromString(it) }.getOrNull() }
}
