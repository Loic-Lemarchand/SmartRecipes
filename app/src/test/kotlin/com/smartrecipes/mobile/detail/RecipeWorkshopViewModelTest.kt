package com.smartrecipes.mobile.detail

import com.smartrecipes.mobile.R
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.ai.LineChange
import com.smartrecipes.shared.domain.ai.LineOp
import com.smartrecipes.shared.domain.ai.LineTarget
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.RecipeRevision
import com.smartrecipes.shared.domain.ai.RevisionProposal
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe
import com.smartrecipes.shared.domain.usecase.recipe.EditRecipe
import com.smartrecipes.shared.i18n.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Atelier de la recette : brouillon, annulation, enregistrement dans la recette ou une copie. */
class RecipeWorkshopViewModelTest {

    private val ai = mockk<RecipeAi>()
    private val saved = mutableListOf<Recipe>()
    private val repository = mockk<RecipeRepository> {
        coEvery { save(any()) } answers {
            saved += firstArg<Recipe>()
        }
    }
    private val owner = UUID(0, 9)
    private val user = mockk<CurrentUserProvider> { every { currentUserId() } returns owner }
    private val recipe = detailRecipe()
    private val vm = RecipeWorkshopViewModel(ai, EditRecipe(repository), CreateManualRecipe(repository), user)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun edit(number: Int, text: String) = RecipeRevision(
        "Je propose ceci.",
        RevisionProposal(changes = listOf(LineChange(LineTarget.INGREDIENT, LineOp.EDIT, number, text)))
    )

    private fun answers(vararg revisions: RecipeRevision) {
        coEvery { ai.revise(any(), any(), any()) } returnsMany revisions.toList()
    }

    private fun flour() = vm.state.value.draft!!.ingredients.first().quantity

    @Test
    fun `les propositions s ajoutent au brouillon, la derniere s annule`() {
        answers(edit(1, "200 g de farine"), edit(2, "4 œufs"))
        vm.open(recipe)
        vm.send(recipe, "Moins de farine")
        vm.send(recipe, "Plus d'œufs")
        assertEquals(2, vm.state.value.changeCount)
        // La seconde demande porte sur le brouillon, pas sur la recette d'origine.
        coVerify { ai.revise(match { it.ingredients.first().quantity == 200.0 }, "Plus d'œufs", any()) }

        vm.undo()
        assertEquals(1, vm.state.value.changeCount)
        assertEquals(200.0, flour())
        assertTrue(vm.state.value.messages.last().undone)
        vm.undo()
        assertEquals(250.0, flour())
        assertNull(vm.state.value.undoable)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `enregistrer dans la recette, puis retablir`() {
        answers(edit(1, "200 g de farine"))
        vm.open(recipe)
        vm.send(recipe, "Moins de farine")
        vm.save(recipe, copyTitle = null)
        assertEquals(recipe.id, saved.single().id)
        assertEquals(200.0, saved.single().ingredients.first().quantity)
        assertEquals(0, vm.state.value.changeCount)
        assertNotNull(vm.state.value.previous)

        vm.restore(saved.single())
        assertEquals(250.0, saved.last().ingredients.first().quantity)
        assertNull(vm.state.value.previous)
    }

    @Test
    fun `enregistrer dans une copie laisse la recette`() {
        answers(edit(1, "200 g de farine"))
        vm.open(recipe)
        vm.send(recipe, "Moins de farine")
        vm.save(recipe, copyTitle = "Tarte (variante)")
        assertTrue(saved.single().id != recipe.id)
        assertEquals("Tarte (variante)", saved.single().title)
        assertEquals(owner, saved.single().ownerId)
        assertEquals(250.0, flour())
    }

    @Test
    fun `les notes ecrites pendant la discussion sont gardees, recette, copie et retablissement`() {
        answers(edit(1, "200 g de farine"), edit(1, "150 g de farine"))
        vm.open(recipe)
        vm.send(recipe, "Moins de farine")
        val noted = recipe.copy(notes = "Se garde 3 jours au frais.")
        vm.save(noted, copyTitle = null)
        vm.restore(saved.last())
        vm.send(saved.last(), "Encore moins de farine")
        vm.save(saved.last().copy(notes = "Se congèle."), copyTitle = "Tarte (variante)")
        assertEquals(
            listOf("Se garde 3 jours au frais.", "Se garde 3 jours au frais.", "Se congèle."),
            saved.map { it.notes }
        )
    }

    @Test
    fun `recette modifiee ailleurs - rien n est ecrase`() {
        answers(edit(1, "200 g de farine"))
        vm.open(recipe)
        vm.send(recipe, "Moins de farine")
        vm.save(recipe.copy(title = "Tarte de papi"), copyTitle = null)
        assertTrue(saved.isEmpty())
        assertEquals(UiText.of(R.string.workshop_conflict), vm.state.value.notice)
        assertEquals(1, vm.state.value.changeCount)
    }

    @Test
    fun `erreur ou proposition impossible - brouillon intact, message a renvoyer`() {
        coEvery { ai.revise(any(), any(), any()) } throws ImportException(ImportError.AiInvalidResponse)
        vm.open(recipe)
        vm.send(recipe, "Plus légère")
        assertNotNull(vm.state.value.messages.single().error)

        answers(edit(7, "sel"), RecipeRevision("• Très bonne recette."))
        vm.retry()
        assertNotNull(vm.state.value.messages.single().error)
        vm.retry()
        assertNull(vm.state.value.messages.single().error)
        assertEquals(0, vm.state.value.changeCount)
    }
}
