package com.smartrecipes.mobile.pinned

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.model.Recipe
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Dessine le tableau « À faire », la question de fin et le réglage dans `build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w360dp-h760dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PinnedScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val recipes = listOf("Tarte aux pommes", "Curry de pois chiches", "Soupe à l’oignon", "Gratin", "Crêpes")
        .mapIndexed { i, title -> detailRecipe().copy(id = UUID(1, i.toLong()), title = title) }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        SmartRecipesTheme(darkTheme = false) { Surface(Modifier.fillMaxSize()) { content() } }
    }

    /** Dessin direct de la vue : `captureToImage` n'aboutit pas sous Robolectric. */
    private fun save(name: String, view: () -> View = { compose.activity.window.decorView }) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val shown = view()
            val bitmap = Bitmap.createBitmap(shown.width, shown.height, Bitmap.Config.ARGB_8888)
            shown.draw(Canvas(bitmap))
            val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `tableau, deplier, ouvrir et desepingler`() {
        var opened: Recipe? = null
        var unpinned: Recipe? = null
        show {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PinnedBoardCard(recipes, onOpen = { opened = it }, onUnpin = { unpinned = it })
                PinPill(pinned = false, onToggle = {})
                PinPill(pinned = true, onToggle = {})
            }
        }
        compose.onNodeWithText("Crêpes").assertDoesNotExist()
        save("epingles-1-tableau")
        compose.onNodeWithText("Curry de pois chiches").performClick()
        assertEquals(recipes[1], opened)
        compose.onNodeWithContentDescription("Désépingler « Gratin »").performClick()
        assertEquals(recipes[3], unpinned)
        compose.onNodeWithText("Tout voir (5)").performClick()
        compose.onNodeWithText("Crêpes").assertExists()
    }

    @Test
    fun `question de fin, ne plus demander`() {
        var answer: Pair<Boolean, Boolean>? = null
        show { UnpinDialog("Tarte aux pommes", onAnswer = { unpin, never -> answer = unpin to never }, onDismiss = {}) }
        compose.onNodeWithText("Ne plus demander").assertIsDisplayed().performClick()
        save("epingles-2-question") { ShadowDialog.getLatestDialog().window!!.decorView }
        compose.onNodeWithText("Désépingler").performClick()
        assertEquals(true to true, answer)
    }

    @Test
    fun reglage() {
        var chosen = AfterCooking.ASK
        show { AfterCookingCard(AfterCooking.ASK, onChange = { chosen = it }, Modifier.padding(16.dp)) }
        save("epingles-3-reglage")
        compose.onNodeWithText("Toujours la garder épinglée").performClick()
        assertEquals(AfterCooking.KEEP, chosen)
    }
}
