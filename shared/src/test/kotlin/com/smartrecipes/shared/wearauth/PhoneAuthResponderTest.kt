package com.smartrecipes.shared.wearauth

import com.smartrecipes.shared.data.remote.CreateDeviceCodeResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PhoneAuthResponderTest {

    private fun responder(
        signedIn: Boolean,
        result: CreateDeviceCodeResult,
        calls: MutableList<String> = mutableListOf()
    ) = PhoneAuthResponder(
        isSignedIn = { signedIn },
        createCode = { node ->
            calls += node
            result
        },
        nowMillis = { 1_000L }
    )

    @Test
    fun `non connecte repond NOT_SIGNED_IN sans appeler create-device-session`() = runTest {
        val calls = mutableListOf<String>()
        val reply = responder(false, CreateDeviceCodeResult.Created("c", 60), calls).respond("req", "node")
        assertEquals(AuthTokenStatus.NOT_SIGNED_IN, reply.status)
        assertEquals("req", reply.requestId)
        assertNull(reply.code)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `OK porte le code et l'expiration absolue, cible le noeud montre`() = runTest {
        val calls = mutableListOf<String>()
        val reply = responder(true, CreateDeviceCodeResult.Created("the-code", 60), calls).respond("req", "watch-node")
        assertEquals(AuthTokenStatus.OK, reply.status)
        assertEquals("the-code", reply.code)
        assertEquals(61_000L, reply.expiresAt)
        assertEquals(listOf("watch-node"), calls)
    }

    @Test
    fun `429 repond RATE_LIMITED avec retry_after_s`() = runTest {
        val reply = responder(true, CreateDeviceCodeResult.RateLimited(42)).respond(null, "n")
        assertEquals(AuthTokenStatus.RATE_LIMITED, reply.status)
        assertEquals(42, reply.retryAfterS)
        assertNull(reply.code)
    }

    @Test
    fun `hors ligne, JWT refuse et erreur serveur sont mappes`() = runTest {
        assertEquals(
            AuthTokenStatus.PHONE_OFFLINE,
            responder(true, CreateDeviceCodeResult.Offline).respond(null, "n").status
        )
        assertEquals(
            AuthTokenStatus.NOT_SIGNED_IN,
            responder(true, CreateDeviceCodeResult.Unauthorized).respond(null, "n").status
        )
        assertEquals(AuthTokenStatus.ERROR, responder(true, CreateDeviceCodeResult.Failed).respond(null, "n").status)
    }
}
