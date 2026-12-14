package com.smartrecipes.shared.wearauth

import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthEvent
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import com.smartrecipes.shared.wearauth.WatchAuthManager.reduce
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Couverture des transitions de la machine à états (design §9.2). */
class WatchAuthManagerTest {

    @Test
    fun `Checking vers SignedIn si session valide`() {
        assertTrue(reduce(WatchAuthState.Checking(), WatchAuthEvent.SessionValid) is WatchAuthState.SignedIn)
    }

    @Test
    fun `Checking vers Requesting si aucune session`() {
        assertTrue(reduce(WatchAuthState.Checking(), WatchAuthEvent.NoSession) is WatchAuthState.Requesting)
    }

    @Test
    fun `Requesting vers PhoneAbsent et AppNotInstalled`() {
        assertTrue(reduce(WatchAuthState.Requesting(), WatchAuthEvent.NoNodeConnected) is WatchAuthState.PhoneAbsent)
        assertTrue(
            reduce(WatchAuthState.Requesting(), WatchAuthEvent.NodeWithoutCapability) is WatchAuthState.AppNotInstalled
        )
    }

    @Test
    fun `Requesting vers WaitingPhone apres envoi`() {
        assertTrue(reduce(WatchAuthState.Requesting(), WatchAuthEvent.RequestSent) is WatchAuthState.WaitingPhone)
    }

    @Test
    fun `WaitingPhone vers Redeeming sur token OK`() {
        val next = reduce(WatchAuthState.WaitingPhone(), WatchAuthEvent.TokenOk("code", 1L))
        assertTrue(next is WatchAuthState.Redeeming)
    }

    @Test
    fun `WaitingPhone vers NotSignedInOnPhone, PhoneError, TimedOut`() {
        assertTrue(
            reduce(WatchAuthState.WaitingPhone(), WatchAuthEvent.TokenNotSignedIn) is WatchAuthState.NotSignedInOnPhone
        )
        assertTrue(
            reduce(
                WatchAuthState.WaitingPhone(),
                WatchAuthEvent.TokenError(AuthTokenStatus.PHONE_OFFLINE, null)
            ) is WatchAuthState.PhoneError
        )
        assertTrue(reduce(WatchAuthState.WaitingPhone(), WatchAuthEvent.WaitTimedOut) is WatchAuthState.TimedOut)
    }

    @Test
    fun `Redeeming vers SignedIn sur succes`() {
        assertTrue(reduce(WatchAuthState.Redeeming(0), WatchAuthEvent.RedeemSucceeded) is WatchAuthState.SignedIn)
    }

    @Test
    fun `Redeeming code invalide relance jusqu'a 3 essais puis RetryExhausted`() {
        // 1er échec : retour à Requesting avec attempts=1.
        val s1 = reduce(WatchAuthState.Redeeming(0), WatchAuthEvent.CodeInvalid)
        assertTrue(s1 is WatchAuthState.Requesting && s1.redeemAttempts == 1)
        // 2e échec : attempts=2.
        val s2 = reduce(WatchAuthState.Redeeming(1), WatchAuthEvent.CodeInvalid)
        assertTrue(s2 is WatchAuthState.Requesting && s2.redeemAttempts == 2)
        // 3e échec : RetryExhausted.
        val s3 = reduce(WatchAuthState.Redeeming(2), WatchAuthEvent.CodeInvalid)
        assertTrue(s3 is WatchAuthState.RetryExhausted)
    }

    @Test
    fun `Redeeming vers WatchOffline si pas de reseau`() {
        assertTrue(
            reduce(WatchAuthState.Redeeming(1), WatchAuthEvent.WatchOfflineDetected) is WatchAuthState.WatchOffline
        )
    }

    @Test
    fun `Retry depuis un etat d'erreur relance Requesting avec compteur reinitialise`() {
        val next = reduce(WatchAuthState.RetryExhausted(), WatchAuthEvent.Retry)
        assertTrue(next is WatchAuthState.Requesting && next.redeemAttempts == 0)
    }

    @Test
    fun `token OK non sollicite depuis PhoneAbsent relance l'echange (connexion auto)`() {
        val next = reduce(WatchAuthState.PhoneAbsent(), WatchAuthEvent.TokenOk("code", 1L))
        assertTrue(next is WatchAuthState.Redeeming)
    }

    @Test
    fun `NotSignedInOnPhone vers Redeeming sur token OK auto`() {
        assertTrue(
            reduce(WatchAuthState.NotSignedInOnPhone(), WatchAuthEvent.TokenOk("c", 1L)) is WatchAuthState.Redeeming
        )
    }

    @Test
    fun `SignedIn ignore un token recu`() {
        val state = WatchAuthState.SignedIn()
        assertEquals(state, reduce(state, WatchAuthEvent.TokenOk("c", 1L)))
    }

    @Test
    fun `Logout depuis SignedIn vers SignedOut puis Requesting`() {
        val out = reduce(WatchAuthState.SignedIn(), WatchAuthEvent.Logout)
        assertTrue(out is WatchAuthState.SignedOut)
        assertTrue(reduce(out, WatchAuthEvent.NoSession) is WatchAuthState.Requesting)
    }

    @Test
    fun `Logout ignore si pas connecte`() {
        val state = WatchAuthState.WaitingPhone()
        assertEquals(state, reduce(state, WatchAuthEvent.Logout))
    }
}
