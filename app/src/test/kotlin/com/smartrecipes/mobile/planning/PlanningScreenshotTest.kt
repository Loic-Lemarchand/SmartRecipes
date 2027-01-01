package com.smartrecipes.mobile.planning

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.cooking.AssistantEntry
import com.smartrecipes.mobile.detail.Summary
import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.ui.components.RecipePickerContent
import com.smartrecipes.mobile.ui.components.RecipePickerTestTags
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dessine le menu de choix des recettes et l'ajout au planning depuis la fiche dans `build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "fr-w360dp-h760dp-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlanningScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2027, 1, 1)
    private val library = listOf(
        "Tarte aux pommes de mamie" to listOf("dessert", "four"),
        "Curry de pois chiches" to listOf("végétarien", "rapide", "plat"),
        "Crêpes" to listOf("dessert", "rapide"),
        "Lasagnes aux épinards" to listOf("végétarien", "four", "plat"),
        "Poulet rôti" to listOf("plat", "four", "poulet")
    ).mapIndexed { i, (title, tags) -> detailRecipe(tags).copy(id = UUID(2, i.toLong()), title = title) }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        SmartRecipesTheme(darkTheme = false) { Surface(Modifier.fillMaxSize()) { content() } }
    }

    private fun shoot(name: String) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun showPicker() = show {
        RecipePickerContent(
            title = "Ajouter à lundi 4 janvier",
            recipes = library,
            selected = setOf(library[1].id),
            onToggle = {},
            confirmLabel = "Ajouter 1 recette"
        )
    }

    @Test
    fun `menu de choix, puis une etiquette`() {
        showPicker()
        shoot("planning-1-choix")
        compose.onNodeWithTag(RecipePickerTestTags.tag("dessert")).performClick()
        compose.onNodeWithText("Crêpes").assertIsDisplayed()
        compose.onNodeWithText("Poulet rôti").assertDoesNotExist()
        shoot("planning-2-etiquette")
    }

    @Test
    fun `menu de choix, recherche sans resultat`() {
        showPicker()
        compose.onNodeWithTag(RecipePickerTestTags.SEARCH).performTextInput("zzz")
        shoot("planning-3-rien")
        compose.onNodeWithText("Tout effacer").performClick()
        compose.onNodeWithText("Poulet rôti").assertIsDisplayed()
    }

    @Test
    fun `fiche, ajouter au planning`() {
        var opened = false
        val recipe = library.first()
        show {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Summary(recipe)
                PlanRecipeEntry(planDayChoices(WeekPlan(), recipe.id.toString(), today), onOpen = { opened = true })
                AssistantEntry(hasConversation = false, onOpen = {}, aboutRecipe = true)
                val planned = WeekPlan().add(today.plusDays(3), recipe).add(today.plusDays(5), recipe)
                PlanRecipeEntry(planDayChoices(planned, recipe.id.toString(), today), onOpen = {})
            }
        }
        shoot("planning-4-fiche")
        compose.onNodeWithText("Ajouter au planning").performClick()
        assertTrue(opened)
    }

    @Test
    fun `choix des jours`() {
        val recipe = library.first()
        val plan = WeekPlan().add(today, library[1]).add(today.plusDays(1), recipe).add(today.plusDays(1), library[4])
        val toggled = mutableListOf<LocalDate>()
        show {
            PlanRecipeContent(
                title = recipe.title,
                choices = planDayChoices(plan, recipe.id.toString(), today),
                followsShopping = true,
                onToggle = { toggled += it },
                onServings = { _, _, _ -> },
                onDone = {}
            )
        }
        shoot("planning-5-jours")
        compose.onNodeWithText("Dimanche 3 janvier").performClick()
        assertEquals(listOf(today.plusDays(2)), toggled)
    }
}
