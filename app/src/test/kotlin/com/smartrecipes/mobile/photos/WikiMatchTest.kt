package com.smartrecipes.mobile.photos

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Règles de la photo du plat sur Wikipédia (2026-11-09), vérifiées sur l'API réelle avec ces exemples. */
class WikiMatchTest {

    @Test
    fun `requetes du plus precis au plus general, mots-cles anglais avant le premier mot seul`() {
        val queries = WikiMatch.queries(
            "Cookies moelleux aux pépites de chocolat",
            "fr",
            listOf("chocolate chip cookies")
        )
        assertEquals(
            listOf(
                WikiQuery("Cookies moelleux aux pépites", "fr", false),
                WikiQuery("Cookies moelleux", "fr", false),
                WikiQuery("chocolate chip cookies", "en", false),
                WikiQuery("Cookies", "fr", true)
            ),
            queries
        )
    }

    @Test
    fun `mots de presentation en tete et apres la virgule ignores`() {
        assertEquals(
            listOf(WikiQuery("crêpes", "fr", false)),
            WikiMatch.queries("Les vraies crêpes faciles", "fr", emptyList())
        )
        assertEquals(
            listOf(WikiQuery("Tori Katsudon", "fr", false), WikiQuery("Tori", "fr", true)),
            WikiMatch.queries("Tori Katsudon, le donburi au poulet pané", "fr", emptyList())
        )
        // Un seul mot significatif : c'est le plat lui-même, pas une catégorie.
        assertEquals(listOf(WikiQuery("Risotto", "fr", false)), WikiMatch.queries("Risotto simple", "fr", emptyList()))
    }

    @Test
    fun `description d'un plat reconnue, pas celle d'une ville ou d'un album`() {
        assertTrue(WikiMatch.isDish("type de biscuit"))
        assertTrue(WikiMatch.isDish("plat à base de pommes de terre"))
        assertTrue(WikiMatch.isDish("mets composé d'une couche fine de pâte"))
        assertTrue(WikiMatch.isDish("spécialité culinaire basque"))
        assertTrue(WikiMatch.isDish("cookie including pieces of chocolate"))
        // « Piémont » commence par « pie » : il faut un mot entier.
        assertFalse(WikiMatch.isDish("chef-lieu de la région du Piémont, Italie"))
        assertFalse(WikiMatch.isDish("album de 1990s"))
        assertFalse(WikiMatch.isDish(null))
    }

    @Test
    fun `le nom trouve ne contient que des mots de la requete ou du titre`() {
        val title = WikiMatch.words("Tori Katsudon, le donburi au poulet pané").toSet()
        assertFalse(WikiMatch.matches("Torino", title))
        val risotto = WikiMatch.words("Risotto au safran et citron caviar").toSet()
        assertTrue(WikiMatch.matches("risotto", risotto))
        assertFalse(WikiMatch.matches("Risotto à la milanaise", risotto))
        assertTrue(WikiMatch.matches("cookies", WikiMatch.words("Cookies moelleux").toSet()))
    }

    @Test
    fun `licences libres acceptees, les autres refusees`() {
        assertEquals("CC BY-SA 4.0", WikiMatch.license("CC BY-SA 4.0"))
        assertEquals("CC BY 2.0", WikiMatch.license("CC BY 2.0"))
        assertEquals("cc0", WikiMatch.license("CC0"))
        assertEquals("pdm", WikiMatch.license("Public domain"))
        assertNull(WikiMatch.license("GFDL"))
        assertNull(WikiMatch.license("FAL"))
        assertNull(WikiMatch.license(null))
    }

    @Test
    fun `auteur en texte simple et miniature a une largeur standard`() {
        assertEquals(
            "Ludovic Péron",
            WikiMatch.plainText(
                "<a href=\"//commons.wikimedia.org/wiki/User:Ludo\" title=\"User:Ludo\">Ludovic Péron</a>"
            )
        )
        assertNull(WikiMatch.plainText("  "))
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2a/G.jpg/330px-G.jpg",
            WikiMatch.resized(
                "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2a/G.jpg/1280px-G.jpg?utm_source=x",
                330
            )
        )
        // Original plus petit que la largeur demandée : pas de miniature, l'original sert tel quel.
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/8/8c/K.jpg",
            WikiMatch.resized("https://upload.wikimedia.org/wikipedia/commons/8/8c/K.jpg?utm_source=x", 330)
        )
    }
}
