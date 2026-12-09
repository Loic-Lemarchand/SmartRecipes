package com.smartrecipes.mobile.auth

import io.github.jan.supabase.auth.user.Identity
import io.github.jan.supabase.auth.user.UserInfo
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SignInMethodsTest {

    private val now = Instant.parse("2026-12-09T12:00:00Z")

    private fun identity(provider: String, createdAt: String = "2026-01-01T00:00:00Z") = mockk<Identity> {
        every { this@mockk.provider } returns provider
        every { this@mockk.createdAt } returns createdAt
    }

    private fun user(vararg identities: Identity, hasPassword: Boolean = false) = mockk<UserInfo> {
        every { this@mockk.identities } returns identities.toList()
        every { userMetadata } returns
            if (hasPassword) buildJsonObject { put(SignInMethods.HAS_PASSWORD, JsonPrimitive(true)) } else null
    }

    @Test
    fun `compte e-mail relie d office a Google - message`() {
        val u = user(identity("email"), identity("google", "2026-12-09T11:59:00Z"))
        assertEquals(SignInNotice.GOOGLE_LINKED, SignInMethods.noticeAfterGoogle(u, passwordWanted = false, now))
    }

    @Test
    fun `connexion Google habituelle - aucun message`() {
        val u = user(identity("email"), identity("google"))
        assertNull(SignInMethods.noticeAfterGoogle(u, passwordWanted = true, now))
    }

    @Test
    fun `compte Google sans mot de passe apres un essai par e-mail - mot de passe propose`() {
        val u = user(identity("google"))
        assertEquals(SignInNotice.OFFER_PASSWORD, SignInMethods.noticeAfterGoogle(u, passwordWanted = true, now))
        assertNull(SignInMethods.noticeAfterGoogle(u, passwordWanted = false, now))
        val withPassword = user(identity("google"), hasPassword = true)
        assertNull(SignInMethods.noticeAfterGoogle(withPassword, passwordWanted = true, now))
    }

    @Test
    fun `mot de passe connu - identite e-mail ou metadonnee`() {
        assertTrue(SignInMethods.hasPassword(user(identity("email"))))
        assertTrue(SignInMethods.hasPassword(user(identity("google"), hasPassword = true)))
        assertFalse(SignInMethods.hasPassword(user(identity("google"))))
    }

    @Test
    fun `regles du mot de passe`() {
        assertEquals(PasswordError.TOO_SHORT, SignInMethods.problemOf("court", "court"))
        assertEquals(PasswordError.MISMATCH, SignInMethods.problemOf("motdepasse1", "motdepasse2"))
        assertNull(SignInMethods.problemOf("motdepasse1", "motdepasse1"))
    }

    @Test
    fun `adresse deja inscrite reconnue a la creation`() {
        assertEquals(SignUpOutcome.ALREADY_REGISTERED, SignUpOutcome.of(user()))
        assertEquals(SignUpOutcome.CONFIRMATION_SENT, SignUpOutcome.of(user(identity("email"))))
        assertEquals(SignUpOutcome.SIGNED_IN, SignUpOutcome.of(null))
    }
}
