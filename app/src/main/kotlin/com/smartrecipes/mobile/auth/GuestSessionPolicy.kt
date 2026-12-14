package com.smartrecipes.mobile.auth

import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Faut-il créer un invité ? (2026-11-09) Uniquement quand supabase-kt a FINI de relire la session
 * enregistrée et n'en a trouvé aucune (`NotAuthenticated`). Pendant la relecture (`Initializing`),
 * hors ligne (`RefreshFailure` : la session enregistrée reste valable) ou si la relecture n'aboutit
 * pas dans le délai : non. Créer un invité trop tôt remplaçait le compte connecté.
 */
internal object GuestSessionPolicy {

    suspend fun needsGuest(status: Flow<SessionStatus>, timeoutMillis: Long): Boolean {
        val settled = withTimeoutOrNull(timeoutMillis) { status.first { it !is SessionStatus.Initializing } }
        return settled is SessionStatus.NotAuthenticated
    }
}
