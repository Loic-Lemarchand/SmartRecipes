package com.smartrecipes.mobile.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.cooking.AssistantEntry
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.i18n.UiText
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Dessine l'en-tête et la nutrition de la fiche (360 dp, en français) dans `build/screenshots` : vérifie
 * qu'aucun état ne plante et permet de relire l'interface sans téléphone ni émulateur.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w360dp-h760dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val estimate = NutritionEstimate(4, 420, 9, 58, 17, 5, 0.8, "La quantité de beurre du moule est estimée.")
    private val manyTags = listOf("dessert", "goûter", "automne", "pommes", "four", "familial", "classique", "tarte")

    private var asked = false

    private fun shoot(
        name: String,
        nutrition: NutritionUi,
        tags: List<String> = manyTags,
        dark: Boolean = false,
        suggesting: Boolean = false
    ) = draw(name, dark) {
        Summary(
            detailRecipe(tags, setOf(DietFlag.VEGETARIAN)),
            kcal = (nutrition as? NutritionUi.Ready)?.estimate?.kcal,
            enriching = suggesting,
            onSuggestTags = {}
        )
        AssistantEntry(hasConversation = false, onOpen = { asked = true }, aboutRecipe = true)
        NutritionCard(nutrition, onEstimate = {}, Modifier.padding(horizontal = ScreenPadding))
    }

    private fun draw(name: String, dark: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
        // L'horloge avance à la main : l'animation de l'IA ne laisse jamais l'écran au repos.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            SmartRecipesTheme(darkTheme = dark) {
                // Comme le Scaffold de la fiche : fond et couleur du texte du thème.
                Surface(Modifier.fillMaxSize()) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `nutrition estimee`() {
        shoot("fiche-1-estimee", NutritionUi.Ready(estimate))
        compose.onNodeWithText("+4").assertIsDisplayed()
        // Question à l'IA sans commencer la recette (2026-12-24).
        compose.onNodeWithText("Une question sur cette recette ?").assertIsDisplayed().performClick()
        assertTrue(asked)
        compose.onNodeWithText("Estimation de l’IA pour 4 pers., à titre indicatif").assertIsDisplayed()
    }

    @Test
    fun `nutrition estimee, sombre`() = shoot("fiche-2-sombre", NutritionUi.Ready(estimate), dark = true)

    @Test
    fun `nutrition a estimer, sans etiquette`() {
        shoot("fiche-3-a-estimer", NutritionUi.Idle, tags = emptyList())
        compose.onNodeWithText("Estimer la nutrition").assertIsDisplayed()
        compose.onNodeWithText("Compléter").assertIsDisplayed()
    }

    @Test
    fun `calculs en cours`() = shoot("fiche-4-en-cours", NutritionUi.Loading, suggesting = true)

    @Test
    fun `notes de la recette et notes personnelles`() {
        draw("fiche-6-notes") {
            val side = Modifier.padding(horizontal = ScreenPadding)
            val notes = "Sortez le beurre une heure avant.\nConservation : 2 jours sous une cloche."
            RecipeNotesCard(notes, side.padding(top = 24.dp))
            PersonalNotesCard(PersonalNotes(4, "Moins de sucre la prochaine fois"), {}, {}, side)
        }
        compose.onNodeWithText("Notes de la recette").assertIsDisplayed()
        compose.onNodeWithText("Conservation : 2 jours sous une cloche.").assertIsDisplayed()
    }

    @Test
    fun `estimation impossible`() = shoot("fiche-5-erreur", NutritionUi.Failed(UiText.of(R.string.free_failed)))
}
