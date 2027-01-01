package com.smartrecipes.mobile.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.ai.LineChange
import com.smartrecipes.shared.domain.ai.LineOp
import com.smartrecipes.shared.domain.ai.LineTarget
import com.smartrecipes.shared.domain.ai.RecipeRevision
import com.smartrecipes.shared.domain.ai.RecipeRevisions
import com.smartrecipes.shared.domain.ai.RevisionProposal
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dessine l'atelier de la recette (360 dp, en français) dans `build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w360dp-h760dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkshopScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val recipe = detailRecipe()
    private var sent: String? = null

    private val actions = WorkshopActions(
        onClose = {},
        onRestart = {},
        onInput = {},
        onSend = { sent = it },
        onRetry = {},
        onUndo = {},
        onSave = {},
        onRestore = {}
    )

    private fun shoot(name: String, state: WorkshopUi, dark: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            SmartRecipesTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize()) { WorkshopContent(recipe, state, actions) }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `atelier au debut`() {
        shoot("atelier-1-debut", WorkshopUi(base = recipe))
        compose.onNodeWithText("Rends-la végétarienne").assertIsDisplayed().performClick()
        assertEquals("Rends-la végétarienne", sent)
    }

    @Test
    fun `avis de l IA`() {
        val review = RecipeRevision(
            "Une bonne base, simple et rapide.\n• Il manque les pommes dans la liste : ajoutez-en 5.\n" +
                "• L'étape 1 ne dit ni la température ni la durée : 180 °C, 35 minutes.",
            suggestions = listOf("Ajoute 5 pommes", "Précise la cuisson")
        )
        val messages = listOf(WorkshopMessage("Que penses-tu de cette recette ?", review))
        shoot("atelier-2-avis", WorkshopUi(base = recipe, messages = messages))
        compose.onNodeWithText("Précise la cuisson").assertIsDisplayed()
    }

    @Test
    fun `changements proposes`() = proposal("atelier-3-changements", dark = false)

    @Test
    fun `changements proposes, sombre`() = proposal("atelier-4-sombre", dark = true)

    private fun proposal(name: String, dark: Boolean) {
        val changes = listOf(
            LineChange(LineTarget.INGREDIENT, LineOp.EDIT, 2, "150 g de compote de pommes"),
            LineChange(LineTarget.INGREDIENT, LineOp.ADD, 2, "1 sachet de levure"),
            LineChange(LineTarget.STEP, LineOp.EDIT, 1, "Mélanger farine, compote et levure, puis cuire 30 min.")
        )
        val revision = RecipeRevision(
            "Je propose de remplacer les œufs par de la compote.",
            RevisionProposal(changes = changes)
        )
        val draft = RecipeRevisions.apply(recipe, revision.proposal!!)!!
        val message = WorkshopMessage("Sans œufs", revision, RecipeRevisions.diff(recipe, draft))
        shoot(name, WorkshopUi(base = recipe, versions = listOf(draft), messages = listOf(message)), dark)
        compose.onNodeWithText("3 changements à enregistrer").assertIsDisplayed()
        compose.onNodeWithTag(RecipeWorkshopTestTags.SAVE).assertIsDisplayed()
    }
}
