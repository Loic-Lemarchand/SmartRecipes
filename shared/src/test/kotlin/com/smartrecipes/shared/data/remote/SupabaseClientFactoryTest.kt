package com.smartrecipes.shared.data.remote

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SupabaseClientFactoryTest {

    @Test
    fun `URL du projet heberge - hote seul (HTTPS)`() {
        assertEquals("abc.supabase.co", SupabaseClientFactory.normalizeUrl(" https://abc.supabase.co/ "))
        assertEquals("abc.supabase.co", SupabaseClientFactory.normalizeUrl("https://abc.supabase.co/rest/v1"))
        assertEquals("abc.supabase.co", SupabaseClientFactory.normalizeUrl("abc.supabase.co"))
    }

    @Test
    fun `pile locale en HTTP - schema garde`() {
        assertEquals("http://localhost:55321", SupabaseClientFactory.normalizeUrl("http://localhost:55321/"))
    }
}
