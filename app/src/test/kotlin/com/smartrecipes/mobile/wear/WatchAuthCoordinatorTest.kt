package com.smartrecipes.mobile.wear

import com.smartrecipes.shared.data.remote.CreateDeviceCodeResult
import com.smartrecipes.shared.data.remote.DeviceSessionsDataSource
import com.smartrecipes.shared.data.remote.dto.DeviceSessionDto
import com.smartrecipes.shared.wearauth.AuthTokenMessage
import com.smartrecipes.shared.wearauth.AuthTokenStatus
import com.smartrecipes.shared.wearauth.PhoneAuthResponder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchAuthCoordinatorTest {

    private class FakeMessenger(
        val connected: Set<String> = setOf("watch"),
        val reachable: Set<String> = setOf("watch")
    ) : WearMessenger {
        val tokens = mutableListOf<Pair<String, AuthTokenMessage>>()
        val logouts = mutableListOf<String>()
        override suspend fun reachableWatchNodeIds() = reachable
        override suspend fun connectedNodeIds() = connected
        override suspend fun sendToken(nodeId: String, message: AuthTokenMessage): Boolean {
            tokens += nodeId to message
            return true
        }
        override suspend fun sendLogout(nodeId: String): Boolean {
            logouts += nodeId
            return true
        }
    }

    private fun responder(
        signedIn: Boolean = true,
        result: CreateDeviceCodeResult = CreateDeviceCodeResult.Created(
            "c",
            60
        )
    ) = PhoneAuthResponder(isSignedIn = { signedIn }, createCode = { result }, nowMillis = { 0L })

    private fun dto(id: UUID) = DeviceSessionDto(
        id = id.toString(),
        ownerId = "o",
        deviceId = "d",
        deviceName = "Watch",
        createdAt = "2026-01-01T00:00:00Z",
        updatedAt = "2026-01-01T00:00:00Z"
    )

    @Test
    fun `demande d'un noeud connecte recoit le code`() = runTest {
        val messenger = FakeMessenger()
        WatchAuthCoordinator(responder(), messenger, mockk()).respondToRequest("watch", "req")
        assertEquals(1, messenger.tokens.size)
        assertEquals(AuthTokenStatus.OK, messenger.tokens.single().second.status)
        assertEquals("req", messenger.tokens.single().second.requestId)
    }

    @Test
    fun `demande d'un noeud non connecte est ignoree`() = runTest {
        val messenger = FakeMessenger(connected = setOf("other"))
        WatchAuthCoordinator(responder(), messenger, mockk()).respondToRequest("watch", "req")
        assertTrue(messenger.tokens.isEmpty())
    }

    @Test
    fun `utilisateur non connecte sur le telephone repond NOT_SIGNED_IN`() = runTest {
        val messenger = FakeMessenger()
        WatchAuthCoordinator(responder(signedIn = false), messenger, mockk()).respondToRequest("watch", null)
        assertEquals(AuthTokenStatus.NOT_SIGNED_IN, messenger.tokens.single().second.status)
    }

    @Test
    fun `connexion automatique envoie un code non sollicite a chaque montre joignable`() = runTest {
        val messenger = FakeMessenger(reachable = setOf("w1", "w2"))
        WatchAuthCoordinator(responder(), messenger, mockk()).pushCodesToReachableWatches()
        assertEquals(setOf("w1", "w2"), messenger.tokens.map { it.first }.toSet())
        assertTrue(messenger.tokens.all { it.second.requestId == null })
    }

    @Test
    fun `deconnexion du telephone revoque chaque montre puis envoie logout`() = runTest {
        val id1 = UUID.randomUUID()
        val id2 = UUID.randomUUID()
        val sessions = mockk<DeviceSessionsDataSource>(relaxed = true)
        coEvery { sessions.listActive() } returns listOf(dto(id1), dto(id2))
        val messenger = FakeMessenger()

        val ok = WatchAuthCoordinator(responder(), messenger, sessions).disconnectAllWatches()

        assertTrue(ok)
        coVerify { sessions.revoke(id1) }
        coVerify { sessions.revoke(id2) }
        assertEquals(listOf("watch"), messenger.logouts)
    }

    @Test
    fun `hors ligne, logout est envoye quand meme et l'echec est signale`() = runTest {
        val sessions = mockk<DeviceSessionsDataSource>()
        coEvery { sessions.listActive() } throws IOException("offline")
        val messenger = FakeMessenger()

        val ok = WatchAuthCoordinator(responder(), messenger, sessions).disconnectAllWatches()

        assertFalse(ok)
        assertEquals(listOf("watch"), messenger.logouts)
    }

    @Test
    fun `deconnecter une montre n'envoie logout que s'il n'en reste aucune`() = runTest {
        val sessions = mockk<DeviceSessionsDataSource>(relaxed = true)
        val messenger = FakeMessenger()
        val coordinator = WatchAuthCoordinator(responder(), messenger, sessions)

        coordinator.disconnectWatch(UUID.randomUUID(), otherActiveCount = 1)
        assertTrue(messenger.logouts.isEmpty())

        coordinator.disconnectWatch(UUID.randomUUID(), otherActiveCount = 0)
        assertEquals(listOf("watch"), messenger.logouts)
    }
}
