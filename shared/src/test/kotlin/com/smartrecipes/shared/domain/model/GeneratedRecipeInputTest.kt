package com.smartrecipes.shared.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Entrée d'une recette inventée (« Mon frigo ») : personnes puis ingrédients. */
class GeneratedRecipeInputTest {

    @Test
    fun `aller-retour, lignes vides ignorees`() {
        val input = GeneratedRecipeInput.encode(3, listOf("œufs", " ", "tomates "))
        assertEquals("personnes: 3\nœufs\ntomates", input)
        assertEquals(3 to listOf("œufs", "tomates"), GeneratedRecipeInput.decode(input))
    }

    @Test
    fun `sans ligne personnes - valeur par defaut`() {
        val default = GeneratedRecipeInput.DEFAULT_SERVINGS
        assertEquals(default to listOf("riz"), GeneratedRecipeInput.decode("riz"))
        assertEquals(default to listOf("riz"), GeneratedRecipeInput.decode("personnes: x\nriz"))
    }
}
