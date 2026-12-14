package com.smartrecipes.wear

import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Démarrage réel de la montre : vraie Application Hilt, vrai graphe d'injection, écran principal
 * créé, repris puis mis en pause. Un plantage au lancement fait échouer ce test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityStartTest {

    @Test
    fun `l application demarre sans planter`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()

        assertFalse(controller.get().isFinishing)
        controller.pause().stop().destroy()
    }
}
