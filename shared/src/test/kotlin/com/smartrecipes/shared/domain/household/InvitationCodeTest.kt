package com.smartrecipes.shared.domain.household

import com.smartrecipes.shared.data.household.SupabaseHouseholdRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InvitationCodeTest {

    @Test
    fun `un code saisi avec tiret espaces ou minuscules est reconnu`() {
        assertEquals("ABCD2345", InvitationCode.normalize(" abcd-2345 "))
        assertEquals("ABCD2345", InvitationCode.normalize("ABCD 2345"))
    }

    @Test
    fun `un lien d'invitation donne son code`() {
        assertEquals("ABCD2345", InvitationCode.normalize(InvitationCode.link("ABCD2345")))
        assertEquals("ABCD2345", InvitationCode.normalize("https://exemple.fr/rejoindre/abcd-2345"))
    }

    @Test
    fun `un code mal forme est refuse avant le serveur`() {
        assertNull(InvitationCode.normalize("ABC"))
        // 0, O, 1, I et L ne sont jamais tirés (illisibles).
        assertNull(InvitationCode.normalize("ABCD0OI1"))
    }

    @Test
    fun `le code s'affiche en deux blocs`() {
        assertEquals("ABCD-2345", InvitationCode.display("ABCD2345"))
    }

    @Test
    fun `les erreurs du serveur sont traduites`() {
        assertEquals(HouseholdError.NOT_OWNER, SupabaseHouseholdRepository.errorOf("P0001 not_owner"))
        assertEquals(HouseholdError.ALREADY_IN_FAMILY, SupabaseHouseholdRepository.errorOf("already_in_family"))
        assertEquals(HouseholdError.ACCOUNT_REQUIRED, SupabaseHouseholdRepository.errorOf("account_required"))
        assertEquals(HouseholdError.UNKNOWN, SupabaseHouseholdRepository.errorOf("boom"))
    }
}
