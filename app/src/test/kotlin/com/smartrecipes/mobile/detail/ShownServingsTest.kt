package com.smartrecipes.mobile.detail

import org.junit.Assert.assertEquals
import org.junit.Test

/** Signalé le 2026-12-24 : la recette démarrait pour le nombre d'origine, pas pour celui choisi. */
class ShownServingsTest {

    @Test
    fun `le nombre choisi sur la fiche passe avant celui de la recette`() {
        assertEquals(4, shownServings(base = 4, live = null, picked = null, saved = null))
        assertEquals(6, shownServings(base = 4, live = null, picked = 6, saved = null))
    }

    @Test
    fun `la recette en cours, puis celle a reprendre, gardent leur nombre`() {
        assertEquals(8, shownServings(base = 4, live = 8, picked = 6, saved = 2))
        assertEquals(2, shownServings(base = 4, live = null, picked = null, saved = 2))
        assertEquals(6, shownServings(base = 4, live = null, picked = 6, saved = 2))
    }

    @Test
    fun `sans nombre de depart, rien a adapter`() {
        assertEquals(0, shownServings(base = null, live = null, picked = 6, saved = null))
    }
}
