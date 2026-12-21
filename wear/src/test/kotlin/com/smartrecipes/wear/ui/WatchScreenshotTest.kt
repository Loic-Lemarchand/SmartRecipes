package com.smartrecipes.wear.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.wear.compose.material3.AppScaffold
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import com.smartrecipes.shared.kitchen.KitchenEffects
import com.smartrecipes.shared.kitchen.KitchenEngine
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import com.smartrecipes.wear.SmartRecipesWearTheme
import com.smartrecipes.wear.auth.WatchAuthScreen
import com.smartrecipes.wear.cooking.AmbientCooking
import com.smartrecipes.wear.cooking.TimerAlert
import com.smartrecipes.wear.cooking.WatchCookingScreen
import com.smartrecipes.wear.cooking.WatchTimersScreen
import io.mockk.mockk
import java.io.File
import java.time.Instant
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Dessine chaque écran de la montre (ronde, 225 dp, en français) dans `build/screenshots` : vérifie
 * qu'aucun ne plante et permet de relire l'interface sans montre ni émulateur.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [33],
    qualifiers = "fr-w225dp-h225dp-small-notlong-round-watch-xhdpi",
    application = android.app.Application::class
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val kitchen = KitchenEngine(
        mockk<UpdateCookingProgress>(relaxed = true),
        mockk<MarkCooked>(relaxed = true),
        mockk<KitchenEffects>(relaxed = true),
        displayTicks = false
    )
    private val crepes = WatchFixtures.crepes
    private val library = WatchLibrary.of(
        all = WatchFixtures.recipes,
        states = listOf(WatchFixtures.state(crepes, favorite = true, cookedAt = Instant.EPOCH)),
        collections = listOf(WatchFixtures.collection(50, "Hiver", 1.0)),
        memberships = emptyMap(),
        cookingHere = true
    )
    private val home = HomeActions({}, {}, {}, {}, {}, {})

    @After
    fun stopKitchen() = kitchen.clear()

    private fun shoot(name: String, content: @Composable () -> Unit) {
        // L'horloge avance à la main : un décompte affiché ne laisse jamais l'écran au repos.
        compose.mainClock.autoAdvance = false
        compose.setContent { SmartRecipesWearTheme { AppScaffold { content() } } }
        compose.mainClock.advanceTimeBy(2_000)
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val size = view.width.toFloat()
            canvas.clipPath(Path().apply { addCircle(size / 2, size / 2, size / 2, Path.Direction.CW) })
            canvas.drawColor(android.graphics.Color.BLACK)
            view.draw(canvas)
            val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun cook(step: Int) = kitchen.start(crepes, step, 4)

    @Test
    fun `accueil au repos`() = shoot("01-accueil") { HomeScreen(library, kitchen.state.value, 3, home) }

    @Test
    fun `accueil pendant la cuisine`() {
        cook(1)
        kitchen.startTimer(crepes.id.toString(), crepes.title, 1, 1_800)
        shoot("02-accueil-cuisine") { HomeScreen(library, kitchen.state.value, 3, home) }
    }

    @Test
    fun `liste des recettes`() = shoot("03-recettes") { RecipeListScreen(RecipeListKind.ALL, library) {} }

    @Test
    fun `fiche recette`() = shoot("04-fiche") {
        RecipeScreen(crepes, library.states[crepes.id], false, RecipeActions({ _, _ -> }, {}, {}))
    }

    @Test
    fun `cuisine, premiere etape`() {
        cook(0)
        shoot("05-cuisine-etape-1") { Cooking() }
    }

    @Test
    fun `cuisine, etape avec minuteur`() {
        cook(1)
        shoot("06-cuisine-etape-2") { Cooking() }
    }

    @Test
    fun `cuisine, minuteur d une autre etape`() {
        cook(2)
        kitchen.startTimer(crepes.id.toString(), crepes.title, 1, 1_800)
        shoot("07-cuisine-minuteur-ailleurs") { Cooking() }
    }

    @Test
    fun `minuteurs`() {
        kitchen.startTimer(crepes.id.toString(), crepes.title, 1, 1_800)
        shoot("08-minuteurs") { WatchTimersScreen(kitchen.state.value.timers, kitchen) }
    }

    @Test
    fun `minuteur termine`() {
        val timer = KitchenTimer.start(crepes.id.toString(), crepes.title, 1, 1, now = 0L)
        shoot("09-minuteur-termine") { TimerAlert(timer, kitchen) }
    }

    @Test
    fun `mode ambiant`() {
        cook(1)
        kitchen.startTimer(crepes.id.toString(), crepes.title, 1, 1_800)
        shoot("10-ambiant") {
            val state = kitchen.state.value
            AmbientCooking(state.session, crepes.steps[1].text, state.timers)
        }
    }

    @Test
    fun `courses`() = shoot("11-courses") { ShoppingScreen(WatchFixtures.shopping) {} }

    @Test
    fun `connexion`() = shoot("12-connexion") { WatchAuthScreen(WatchAuthState.PhoneAbsent(), {}, {}, {}) }

    @Composable
    private fun Cooking() {
        val state = kitchen.state.value
        WatchCookingScreen(checkNotNull(state.session), state, crepes, kitchen) {}
    }
}
