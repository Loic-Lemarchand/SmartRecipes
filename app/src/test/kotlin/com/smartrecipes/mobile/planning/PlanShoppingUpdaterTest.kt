package com.smartrecipes.mobile.planning

import com.smartrecipes.mobile.detail.detailRecipe
import com.smartrecipes.mobile.fridge.PantryPrefs
import com.smartrecipes.mobile.household.SharedRecipeCache
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.shopping.PlanContribution
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.SyncPlanShopping
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** La liste de courses suit le planning, aussi quand la recette est ajoutée depuis sa fiche. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanShoppingUpdaterTest {

    private val dispatcher = StandardTestDispatcher()
    private val day = LocalDate.of(2027, 1, 1)
    private val monday = WeekPlan.mondayOf(day)
    private val recipe = detailRecipe()
    private val syncPlan = mockk<SyncPlanShopping>()
    private val shared = mockk<SharedRecipeCache>()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun updater(plan: WeekPlan, library: List<Recipe>): PlanShoppingUpdater {
        val store = mockk<WeekPlanStore>(relaxUnitFun = true)
        every { store.plan } returns MutableStateFlow(plan)
        coEvery { store.current() } returns plan
        val observe = mockk<ObserveLibrary>()
        every { observe() } returns flowOf(library)
        val ensureList = mockk<EnsureShoppingList>()
        coEvery { ensureList() } returns mockk<ShoppingList> { every { id } returns UUID(0, 9) }
        val pantry = mockk<PantryPrefs>()
        coEvery { pantry.skipped(any()) } returns emptySet()
        every { shared.recipes } returns MutableStateFlow(emptyMap())
        coEvery { syncPlan(any(), any(), any(), any(), any()) } returns PlanContribution()
        return PlanShoppingUpdater(store, observe, ensureList, syncPlan, pantry, shared)
    }

    private val planned = WeekPlan().add(day, recipe)
    private val followed = planned.withShopping(monday, UUID(0, 9), PlanContribution())

    @Test
    fun `plusieurs changements de suite, une seule mise a jour`() = runTest(dispatcher) {
        val updater = updater(followed, listOf(recipe))
        repeat(3) { updater.changed(day) }
        advanceUntilIdle()
        coVerify(exactly = 1) { syncPlan(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `semaine sans liste, rien a mettre a jour`() = runTest(dispatcher) {
        updater(planned, listOf(recipe)).changed(day)
        advanceUntilIdle()
        coVerify(exactly = 0) { syncPlan(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `recette de la famille illisible sans reseau, liste laissee telle quelle`() = runTest(dispatcher) {
        coEvery { shared.ensure(any()) } returns false
        updater(followed, emptyList()).changed(day)
        advanceUntilIdle()
        coVerify(exactly = 0) { syncPlan(any(), any(), any(), any(), any()) }
    }
}
