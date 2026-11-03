package com.smartrecipes.shared.wearauth

import com.smartrecipes.shared.data.remote.RedeemDeviceCodeResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class WatchSessionRedeemerTest {

    private class MemoryFlag(var pending: Boolean = false) : RegistrationFlag {
        override suspend fun isPending() = pending
        override suspend fun setPending(pending: Boolean) {
            this.pending = pending
        }
    }

    private fun redeemer(
        redeem: RedeemDeviceCodeResult = RedeemDeviceCodeResult.TokenHash("hash"),
        verify: suspend (String) -> Unit = {},
        register: suspend (String) -> Unit = {},
        flag: RegistrationFlag = MemoryFlag(),
    ) = WatchSessionRedeemer({ _, _ -> redeem }, verify, register, flag)

    @Test
    fun `succes complet verifie le token_hash et enregistre l'appareil`() = runTest {
        val verified = mutableListOf<String>()
        val registered = mutableListOf<String>()
        val result = redeemer(verify = { verified += it }, register = { registered += it })
            .redeem("code", "node", "Pixel Watch")
        assertEquals(WatchRedeemResult.SUCCESS, result)
        assertEquals(listOf("hash"), verified)
        assertEquals(listOf("Pixel Watch"), registered)
    }

    @Test
    fun `code invalide, hors ligne et erreur serveur du redeem`() = runTest {
        assertEquals(WatchRedeemResult.CODE_INVALID, redeemer(RedeemDeviceCodeResult.CodeInvalid).redeem("c", "n", "w"))
        assertEquals(WatchRedeemResult.OFFLINE, redeemer(RedeemDeviceCodeResult.Offline).redeem("c", "n", "w"))
        assertEquals(WatchRedeemResult.CODE_INVALID, redeemer(RedeemDeviceCodeResult.Failed).redeem("c", "n", "w"))
    }

    @Test
    fun `verifyOtp sans reseau mene a OFFLINE sans enregistrement`() = runTest {
        var registered = false
        val result = redeemer(verify = { throw IOException("offline") }, register = { registered = true })
            .redeem("c", "n", "w")
        assertEquals(WatchRedeemResult.OFFLINE, result)
        assertFalse(registered)
    }

    @Test
    fun `echec transitoire de register ne bloque pas la connexion et leve le drapeau`() = runTest {
        val flag = MemoryFlag()
        val result = redeemer(register = { throw IOException("net") }, flag = flag).redeem("c", "n", "w")
        assertEquals(WatchRedeemResult.SUCCESS, result)
        assertTrue(flag.pending)
    }

    @Test
    fun `retryPendingRegistration reessaie tant que le drapeau est leve`() = runTest {
        val flag = MemoryFlag(pending = true)
        var calls = 0
        val r = redeemer(register = { calls++ }, flag = flag)
        r.retryPendingRegistration("w")
        assertEquals(1, calls)
        assertFalse(flag.pending)
        r.retryPendingRegistration("w")
        assertEquals(1, calls)
    }
}
