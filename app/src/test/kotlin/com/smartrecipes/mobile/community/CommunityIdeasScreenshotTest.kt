package com.smartrecipes.mobile.community

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dessine les cartes de la Communauté choisies par l'IA dans `build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w420dp-h680dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CommunityIdeasScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `raison de l IA sur les cartes`() {
        compose.setContent {
            SmartRecipesTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        CommunityHeroCard(
                            card("Palak paneer", listOf("plat")),
                            onClick = {},
                            reason = "Dans l'esprit de votre dahl"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            CommunityTile(
                                card("Soupe de poireaux", listOf("soupe")),
                                onClick = {},
                                reason = "De saison, prête en 40 minutes"
                            )
                            CommunityTile(card("Gratin de chou-fleur", listOf("plat")), onClick = {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Dans l'esprit de votre dahl").assertIsDisplayed()
        compose.onNodeWithText("De saison, prête en 40 minutes").assertIsDisplayed()
        compose.waitForIdle()
        compose.runOnUiThread {
            val shown = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(shown.width, shown.height, Bitmap.Config.ARGB_8888)
            shown.draw(Canvas(bitmap))
            val file = File("build/screenshots/communaute-ia.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
