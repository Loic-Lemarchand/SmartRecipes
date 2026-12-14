package com.smartrecipes.mobile.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountSwitchPolicyTest {

    @Test
    fun `un compte remplace un autre compte - copie locale du precedent effacee`() {
        assertEquals(AccountChange.OTHER_ACCOUNT, AccountSwitchPolicy.classify("a", false, "b", false))
    }

    @Test
    fun `l invite devient un compte - fusion`() {
        assertEquals(AccountChange.GUEST_MERGE, AccountSwitchPolicy.classify("invite", true, "compte", false))
    }

    @Test
    fun `reconnexion au meme compte - rien a effacer`() {
        assertEquals(AccountChange.SAME_USER, AccountSwitchPolicy.classify("a", false, "a", false))
    }

    @Test
    fun `aucune session avant - rien a effacer`() {
        assertEquals(AccountChange.SAME_USER, AccountSwitchPolicy.classify(null, false, "b", false))
    }

    @Test
    fun `connexion sans effet - toujours invite ou sans utilisateur`() {
        assertEquals(AccountChange.SAME_USER, AccountSwitchPolicy.classify("a", false, "invite", true))
        assertEquals(AccountChange.SAME_USER, AccountSwitchPolicy.classify("a", false, null, false))
    }
}
