package com.smartrecipes.mobile.pinned

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.repository.UserStateRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Fin d'une recette épinglée : question, réponse retenue (« Ne plus demander »), réglage. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PinnedRecipesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val states = mockk<UserStateRepository>(relaxed = true)
    private val recipe = UUID(0, 1)

    @Before
    fun setUp() {
        context.getSharedPreferences("pinned", Context.MODE_PRIVATE).edit().clear().commit()
        pinnedSince(Instant.EPOCH)
    }

    private fun pinnedSince(at: Instant?) {
        val state = UserRecipeState(
            id = UUID(0, 2), ownerId = UUID(0, 3), recipeId = recipe, isFavorite = false, personalRating = null,
            personalNotes = null, lastCookedAt = null, cookingActive = false, cookingStep = null,
            cookingServings = null, checkedIngredientIds = emptyList(), updatedAt = Instant.EPOCH, pinnedAt = at
        )
        every { states.observe(recipe) } returns flowOf(state)
    }

    private fun pinned() = PinnedRecipes(context, states)

    @Test
    fun `par defaut, demande puis desepingle sans retenir la reponse`() = runBlocking {
        val pinned = pinned()
        pinned.onCooked(recipe, "Tarte")
        assertEquals(UnpinQuestion(recipe, "Tarte"), pinned.question.value)
        pinned.answer(unpin = true, remember = false)
        assertNull(pinned.question.value)
        assertEquals(AfterCooking.ASK, pinned.afterCooking.value)
        coVerify(exactly = 1) { states.setPinned(recipe, null) }
    }

    @Test
    fun `une recette pas epinglee ne demande rien`() = runBlocking {
        pinnedSince(null)
        val pinned = pinned()
        pinned.onCooked(recipe, "Tarte")
        assertNull(pinned.question.value)
    }

    @Test
    fun `ne plus demander retient desepingler, meme apres un redemarrage`() = runBlocking {
        pinned().apply {
            onCooked(recipe, "Tarte")
            answer(unpin = true, remember = true)
        }
        val again = pinned()
        assertEquals(AfterCooking.UNPIN, again.afterCooking.value)
        again.onCooked(recipe, "Tarte")
        assertNull(again.question.value)
        coVerify(exactly = 2) { states.setPinned(recipe, null) }
    }

    @Test
    fun `ne plus demander retient garder, et le reglage remet la question`() = runBlocking {
        val pinned = pinned()
        pinned.onCooked(recipe, "Tarte")
        pinned.answer(unpin = false, remember = true)
        pinned.onCooked(recipe, "Tarte")
        assertNull(pinned.question.value)
        coVerify(exactly = 0) { states.setPinned(any(), any()) }

        pinned.setAfterCooking(AfterCooking.ASK)
        pinned.onCooked(recipe, "Tarte")
        assertEquals(UnpinQuestion(recipe, "Tarte"), pinned.question.value)
    }
}
