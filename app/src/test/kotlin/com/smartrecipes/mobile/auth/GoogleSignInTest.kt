package com.smartrecipes.mobile.auth

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GoogleSignInTest {

    @Test
    fun `le nonce est aleatoire et assez long`() {
        val a = GoogleNonce.random()
        val b = GoogleNonce.random()
        assertNotEquals(a, b)
        assertTrue(a.length >= 43) // 32 octets en base64 sans remplissage
    }

    @Test
    fun `empreinte SHA-256 en hexadecimal minuscule`() {
        // Valeur connue : SHA-256("abc").
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            GoogleNonce.sha256Hex("abc")
        )
    }

    @Test
    fun `erreurs de Credential Manager traduites`() {
        assertEquals(GoogleSignInOutcome.Cancelled, outcomeOf(GetCredentialCancellationException()))
        assertEquals(GoogleSignInOutcome.NoAccount, outcomeOf(NoCredentialException()))
        assertEquals(GoogleSignInOutcome.Failed, outcomeOf(GetCredentialUnknownException()))
    }
}
