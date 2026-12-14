package com.smartrecipes.mobile.auth

import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionSource
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Création d'un invité (2026-11-09) : jamais pendant la relecture de la session enregistrée, sinon
 * le compte connecté était remplacé par un invité et ses recettes effacées du téléphone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestSessionPolicyTest {

    private val account = SessionStatus.Authenticated(
        UserSession(accessToken = "a", refreshToken = "r", expiresIn = 3600, tokenType = "bearer"),
        SessionSource.Storage
    )

    @Test
    fun `session relue apres le demarrage - pas d'invite`() = runTest {
        val status = MutableStateFlow<SessionStatus>(SessionStatus.Initializing)
        var needed: Boolean? = null
        launch { needed = GuestSessionPolicy.needsGuest(status, timeoutMillis = 20_000) }
        advanceTimeBy(1_500)
        assertTrue(needed == null, "décision attendue seulement après la relecture")
        status.value = account
        advanceTimeBy(10)
        assertFalse(needed!!)
    }

    @Test
    fun `aucune session enregistree - invite cree`() = runTest {
        val status = MutableStateFlow<SessionStatus>(SessionStatus.Initializing)
        var needed: Boolean? = null
        launch { needed = GuestSessionPolicy.needsGuest(status, timeoutMillis = 20_000) }
        status.value = SessionStatus.NotAuthenticated(isSignOut = false)
        advanceTimeBy(10)
        assertTrue(needed!!)
    }

    @Test
    fun `hors ligne ou relecture trop longue - la session enregistree est gardee`() = runTest {
        val offline =
            MutableStateFlow<SessionStatus>(SessionStatus.RefreshFailure(RefreshFailureCause.NetworkError(Exception())))
        assertFalse(GuestSessionPolicy.needsGuest(offline, timeoutMillis = 20_000))
        val stuck = MutableStateFlow<SessionStatus>(SessionStatus.Initializing)
        assertFalse(GuestSessionPolicy.needsGuest(stuck, timeoutMillis = 20_000))
    }
}
