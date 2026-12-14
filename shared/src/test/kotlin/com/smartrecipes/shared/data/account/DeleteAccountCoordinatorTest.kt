package com.smartrecipes.shared.data.account

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeleteAccountCoordinatorTest {

    @Test
    fun `une confirmation incorrecte ne supprime rien`() = runBlocking {
        var wiped = false
        var serverCalled = false
        val coordinator = DeleteAccountCoordinator(
            deleteAccountOnServer = {
                serverCalled = true
                true
            },
            wiper = { wiped = true },
            signOut = {}
        )
        val result = coordinator.deleteAccount("supprimer") // minuscule : invalide
        assertEquals(DeleteAccountResult.InvalidConfirmation, result)
        assertFalse(serverCalled)
        assertFalse(wiped)
    }

    @Test
    fun `le cache local n'est efface qu'apres succes serveur`() = runBlocking {
        var wiped = false
        var signedOut = false
        val coordinator = DeleteAccountCoordinator(
            deleteAccountOnServer = { true },
            wiper = { wiped = true },
            signOut = { signedOut = true }
        )
        val result = coordinator.deleteAccount("SUPPRIMER")
        assertEquals(DeleteAccountResult.Success, result)
        assertTrue(wiped)
        assertTrue(signedOut)
    }

    @Test
    fun `un echec serveur conserve les donnees locales`() = runBlocking {
        var wiped = false
        val coordinator = DeleteAccountCoordinator(
            deleteAccountOnServer = { false },
            wiper = { wiped = true },
            signOut = {}
        )
        val result = coordinator.deleteAccount("SUPPRIMER")
        assertTrue(result is DeleteAccountResult.ServerError)
        assertFalse(wiped, "aucun effacement local si le serveur échoue")
    }

    @Test
    fun `une exception serveur est traitee comme un echec`() = runBlocking {
        var wiped = false
        val coordinator = DeleteAccountCoordinator(
            deleteAccountOnServer = { throw RuntimeException("réseau") },
            wiper = { wiped = true },
            signOut = {}
        )
        val result = coordinator.deleteAccount("SUPPRIMER")
        assertTrue(result is DeleteAccountResult.ServerError)
        assertFalse(wiped)
    }
}
