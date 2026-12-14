package com.smartrecipes.mobile.fridge

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FridgeEntriesTest {

    @Test
    fun `un ajout est en minuscules sans vide ni doublon`() {
        val result = FridgeViewModel.withAdded(listOf("œufs", "crème"), listOf(" Tomates ", "", "CREME", "lait"))

        assertEquals(listOf("œufs", "crème", "tomates", "lait"), result)
    }

    @Test
    fun `l ancienne liste du telephone complete celle du compte`() {
        val result = FridgeLegacyStore.merge(listOf("lait", "beurre"), listOf("Beurre", "pâtes"))

        assertEquals(listOf("lait", "beurre", "pâtes"), result)
    }
}
