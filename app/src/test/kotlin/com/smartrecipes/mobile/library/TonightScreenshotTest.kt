package com.smartrecipes.mobile.library

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.suggestion.CookAgainReason
import com.smartrecipes.shared.domain.suggestion.CookAgainSuggestion
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dessine « Ce soir ? » choisi par l'IA dans `build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w420dp-h340dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TonightScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `choix de l IA, recette et Communaute`() {
        var opened: String? = null
        val recipe = detailRecipe().copy(title = "Curry de pois chiches")
        val dish = SavedCommunityDish("v1", "Gratin de pâtes au chou-fleur", null, listOf("plat"))
        val ideas = listOf(
            TonightIdea(
                suggestion = CookAgainSuggestion(recipe, CookAgainReason.FAVORITE, 60),
                reason = "Un de vos favoris, pas fait depuis 2 mois"
            ),
            TonightIdea(dish = dish, reason = "Bien chaud pour un soir de janvier")
        )
        compose.setContent {
            SmartRecipesTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    TonightRow(ideas, onOpen = {}, onOpenCommunity = { opened = it }, Modifier.padding(16.dp))
                }
            }
        }
        compose.onNodeWithText("Communauté").assertIsDisplayed()
        compose.onNodeWithText("Un de vos favoris, pas fait depuis 2 mois").assertIsDisplayed()
        compose.waitForIdle()
        compose.runOnUiThread {
            val shown = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(shown.width, shown.height, Bitmap.Config.ARGB_8888)
            shown.draw(Canvas(bitmap))
            val file = File("build/screenshots/ce-soir.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("Gratin de pâtes au chou-fleur").performClick()
        assertEquals("v1", opened)
    }
}
