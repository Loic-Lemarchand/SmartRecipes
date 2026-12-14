package com.smartrecipes.shared.data.auth

import java.util.Base64
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Invité reconnu au claim `is_anonymous` du jeton d'accès (application sans compte). */
class GuestTokenTest {

    private fun jwt(payload: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        return "${encoder.encodeToString("{}".toByteArray())}.${encoder.encodeToString(payload.toByteArray())}.sig"
    }

    @Test
    fun `jeton d un invite`() {
        assertTrue(GuestToken.isAnonymous(jwt("""{"sub":"u1","is_anonymous":true}""")))
    }

    @Test
    fun `compte, jeton absent ou illisible`() {
        assertFalse(GuestToken.isAnonymous(jwt("""{"sub":"u1","is_anonymous":false}""")))
        assertFalse(GuestToken.isAnonymous(jwt("""{"sub":"u1"}""")))
        assertFalse(GuestToken.isAnonymous(null))
        assertFalse(GuestToken.isAnonymous("pas-un-jwt"))
    }
}
