package com.smartrecipes.mobile.photos

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Requêtes Openverse (index anglais) tirées des titres français des recettes. */
class FoodQueryTest {

    @Test
    fun `titre francais traduit, puis raccourci`() {
        assertEquals(
            listOf("cookies chip chocolate", "cookies chip", "cookies", "cookies eclats chocolat"),
            FoodQuery.candidates("Cookies aux éclats de chocolat")
        )
    }

    @Test
    fun `plat regional ramene a son ingredient principal`() {
        assertEquals("chicken peppers", FoodQuery.candidates("Poulet basquaise").first())
        assertEquals("pasta carbonara", FoodQuery.candidates("Pâtes carbonara").first())
    }

    @Test
    fun `expressions traduites d un bloc`() {
        assertEquals("gratin potato", FoodQuery.candidates("Gratin de pommes de terre").first())
        assertEquals("seafood paella", FoodQuery.candidates("Fruits de mer en paella").first())
    }

    @Test
    fun `mots inconnus gardes en dernier recours, titre vide sans requete`() {
        assertEquals(listOf("zorglub"), FoodQuery.candidates("Le zorglub"))
        assertTrue(FoodQuery.candidates("  ").isEmpty())
    }
}
