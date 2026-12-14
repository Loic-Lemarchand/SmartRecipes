package com.smartrecipes.shared.wearauth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WearAuthCodecTest {

    @Test
    fun `round-trip de la demande`() {
        val msg = AuthRequestMessage(requestId = "req-1", deviceName = "Pixel Watch 3")
        val decoded = WearAuthCodec.decodeRequest(WearAuthCodec.encodeRequest(msg))
        assertEquals(msg, decoded)
    }

    @Test
    fun `round-trip du token OK avec code`() {
        val msg = AuthTokenMessage(requestId = "req-1", status = AuthTokenStatus.OK, code = "abc", expiresAt = 123L)
        val decoded = WearAuthCodec.decodeToken(WearAuthCodec.encodeToken(msg))
        assertEquals(msg, decoded)
    }

    @Test
    fun `round-trip du token d'erreur`() {
        val msg = AuthTokenMessage(status = AuthTokenStatus.RATE_LIMITED, retryAfterS = 60)
        val decoded = WearAuthCodec.decodeToken(WearAuthCodec.encodeToken(msg))
        assertEquals(AuthTokenStatus.RATE_LIMITED, decoded?.status)
        assertEquals(60, decoded?.retryAfterS)
    }

    @Test
    fun `round-trip du logout`() {
        val decoded = WearAuthCodec.decodeLogout(WearAuthCodec.encodeLogout())
        assertEquals(1, decoded?.version)
    }

    @Test
    fun `un message mal forme est ignore`() {
        assertNull(WearAuthCodec.decodeToken("pas du json".toByteArray()))
    }

    @Test
    fun `une version inconnue est ignoree`() {
        val raw = """{"v":99,"status":"OK","code":"x"}""".toByteArray()
        assertNull(WearAuthCodec.decodeToken(raw))
    }
}
