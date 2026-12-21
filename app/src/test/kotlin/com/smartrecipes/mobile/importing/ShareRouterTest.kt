package com.smartrecipes.mobile.importing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ShareRouterTest {

    @Test
    fun `un lien seul est route vers URL`() {
        val t = ShareRouter.routeText("https://example.com/recette")
        assertTrue(t is ShareTarget.Url && t.url == "https://example.com/recette")
    }

    @Test
    fun `un lien en tete de legende est route vers URL`() {
        val t = ShareRouter.routeText("https://insta.com/p/abc regardez cette recette !")
        assertTrue(t is ShareTarget.Url)
    }

    @Test
    fun `plusieurs liens partent en texte, pour un choix`() {
        val t = ShareRouter.routeText("https://example.com/tarte\nhttps://example.com/flan")
        assertTrue(t is ShareTarget.Text)
    }

    @Test
    fun `un texte long sans lien est route vers Text`() {
        val t = ShareRouter.routeText("Mélangez la farine et les oeufs puis cuire 20 minutes au four.")
        assertTrue(t is ShareTarget.Text)
    }

    @Test
    fun `un texte trop court est non supporte`() {
        assertEquals(ShareTarget.Unsupported, ShareRouter.routeText("court"))
    }

    @Test
    fun `les images sont limitees a 30`() {
        val uris = (1..35).map { "content://img/$it" }
        val t = ShareRouter.routeImages(uris)
        assertTrue(t is ShareTarget.Images && t.uris.size == 30)
    }
}

class ClipboardDetectorTest {

    @Test
    fun `un lien copie est propose une fois`() {
        val p = ClipboardDetector.detectLink("https://example.com/r", emptySet())
        assertTrue(p != null)
        // Déjà proposé : plus rien.
        assertNull(ClipboardDetector.detectLink("https://example.com/r", setOf(p!!.hash)))
    }

    @Test
    fun `un presse-papiers sans lien ne propose rien`() {
        assertNull(ClipboardDetector.detectLink("juste du texte", emptySet()))
        assertNull(ClipboardDetector.detectLink("", emptySet()))
        assertNull(ClipboardDetector.detectLink(null, emptySet()))
    }

    @Test
    fun `liens equivalents (tracking) partagent le meme hash`() {
        val a = ClipboardDetector.detectLink("https://example.com/r?utm_source=x", emptySet())
        val b = ClipboardDetector.detectLink("https://example.com/r", emptySet())
        assertEquals(a?.hash, b?.hash)
    }
}
