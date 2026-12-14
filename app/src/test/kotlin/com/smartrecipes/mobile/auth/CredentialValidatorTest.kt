package com.smartrecipes.mobile.auth

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validation locale des identifiants (design §8). */
class CredentialValidatorTest {

    @Test
    fun `e-mails valides`() {
        assertTrue(CredentialValidator.isValidEmail("a@b.co"))
        assertTrue(CredentialValidator.isValidEmail("alice.dupont@example.com"))
    }

    @Test
    fun `e-mails invalides`() {
        assertFalse(CredentialValidator.isValidEmail(""))
        assertFalse(CredentialValidator.isValidEmail("alice"))
        assertFalse(CredentialValidator.isValidEmail("alice@"))
        assertFalse(CredentialValidator.isValidEmail("alice@example"))
        assertFalse(CredentialValidator.isValidEmail("a b@example.com"))
    }

    @Test
    fun `mot de passe entre 8 et 72`() {
        assertFalse(CredentialValidator.isValidPassword("short"))
        assertTrue(CredentialValidator.isValidPassword("12345678"))
        assertTrue(CredentialValidator.isValidPassword("a".repeat(72)))
        assertFalse(CredentialValidator.isValidPassword("a".repeat(73)))
    }

    @Test
    fun `canSubmit exige e-mail et mot de passe valides`() {
        assertTrue(CredentialValidator.canSubmit("alice@example.com", "password1"))
        assertFalse(CredentialValidator.canSubmit("alice", "password1"))
        assertFalse(CredentialValidator.canSubmit("alice@example.com", "short"))
    }
}
