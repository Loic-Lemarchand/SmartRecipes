package com.smartrecipes.mobile.cooking

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.kitchen.CookingSession
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Dessine la recette en cours (360 dp, en français) dans `build/screenshots`, et vérifie que l'étape,
 * ses quantités et les boutons sont à l'écran sans défiler.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w360dp-h760dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CookingScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun ingredient(n: Long, quantity: Double, unit: UnitCode?, name: String, group: String) =
        Ingredient(UUID(1, n), n.toInt(), group, quantity, null, unit, name, null, null)

    private val recipe = detailRecipe().copy(
        ingredients = listOf(
            ingredient(0, 250.0, UnitCode.G, "farine de blé", "Pâte"),
            ingredient(1, 125.0, UnitCode.G, "beurre froid", "Pâte"),
            ingredient(2, 5.0, null, "pommes", "Garniture"),
            ingredient(3, 80.0, UnitCode.G, "sucre", "Garniture"),
            ingredient(4, 2.0, UnitCode.TBSP, "crème épaisse", "Garniture")
        ),
        steps = listOf(
            "Sabler 250 g de farine avec 125 g de beurre du bout des doigts, puis former une boule.",
            "Étaler la pâte.",
            "Éplucher les 5 pommes, les couper en fines lamelles et les disposer en rosace sur la pâte, en les " +
                "faisant se chevaucher. Saupoudrer de 80 g de sucre, puis enfourner pour 35 minutes à 180 °C, " +
                "jusqu'à ce que les bords soient bien dorés."
        ).mapIndexed { i, text -> Step(UUID(2, i.toLong()), i, text, null) }
    )
    private val id = recipe.id.toString()
    private var wentTo: Int? = null
    private var people: Int? = null

    private fun actions(ask: Boolean) = CookingActions(
        onMinimize = {}, onStop = {}, onDone = {}, onGoTo = { wentTo = it }, onServings = { people = it },
        onHandsFree = {}, onStartTimer = { _, _ -> }, onToggleTimer = {}, onAddMinute = {}, onStopTimer = {},
        onAsk = if (ask) ({}) else null
    )

    private fun cooking(
        name: String,
        step: Int,
        timers: List<KitchenTimer> = emptyList(),
        servings: Int = 4,
        dark: Boolean = false,
        ask: Boolean = true
    ) = shoot(name, dark) {
        val session = CookingSession(id, recipe.title, step, recipe.steps.size, servings)
        CookingLayout(
            recipe = recipe,
            session = session,
            state = KitchenState(session, timers, now = NOW, panelOpen = true),
            pager = rememberPagerState(initialPage = step) { recipe.steps.size },
            handsFree = false,
            hasConversation = false,
            actions = actions(ask)
        )
    }

    private fun shoot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { SmartRecipesTheme(darkTheme = dark) { Surface { content() } } }
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `etape courte, quantites pour huit personnes`() {
        cooking("cuisine-1-etape", step = 0, servings = 8)
        compose.onNodeWithText("Sabler 500 g de farine", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Ensuite : Étaler la pâte.").assertIsDisplayed()
        compose.onNodeWithTag(CookingPanelTestTags.INGREDIENTS).assertIsDisplayed()
        compose.onNodeWithText("8 pers.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Moins de personnes").performClick()
        assertEquals(7, people)
        compose.onNodeWithTag(CookingPanelTestTags.NEXT).performClick()
        assertEquals(1, wentTo)
    }

    @Test
    fun `etape tres courte, sans assistant`() = cooking("cuisine-2-courte", step = 1, ask = false)

    @Test
    fun `etape longue, minuteur a lancer`() {
        cooking("cuisine-3-longue", step = 2)
        compose.onNodeWithTag(CookingPanelTestTags.START_TIMER).assertIsDisplayed()
    }

    @Test
    fun `minuteurs en cours, sombre`() {
        val oven = KitchenTimer.start(id, recipe.title, 0, 600, NOW - 200_000, "Préchauffage du four")
        val baking = KitchenTimer.start(id, recipe.title, 2, 2100, NOW - 500_000)
        cooking("cuisine-4-minuteurs", step = 2, timers = listOf(baking, oven), dark = true)
    }

    @Test
    @Config(qualifiers = "fr-w760dp-h360dp-land-xhdpi")
    fun `telephone couche`() {
        cooking("cuisine-5-couche", step = 2)
        compose.onNodeWithTag(CookingPanelTestTags.START_TIMER).assertIsDisplayed()
    }

    @Test
    fun `tous les ingredients`() {
        shoot("cuisine-6-ingredients") { CookingIngredients(recipe, servings = 6, onServings = {}) }
        compose.onNodeWithText("375 g").assertIsDisplayed()
    }

    private companion object {
        const val NOW = 1_000_000L
    }
}
