package com.smartrecipes.shared.domain.usecase.shopping

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.model.ShoppingListId
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.shopping.AisleClassifier
import com.smartrecipes.shared.domain.shopping.PlanContribution
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** « La liste suit le planning » : seule la différence avec ce que le planning avait ajouté change. */
class SyncPlanShoppingTest {

    private val classifier = AisleClassifier.fromResources()
    private val merger = ShoppingListMerger(classifier)

    private val crepes = recipe(
        "Crêpes",
        servings = 4,
        ingredient("farine", 250.0, UnitCode.G),
        ingredient("oeuf", 4.0, UnitCode.PIECE),
        ingredient("sel", null, null)
    )
    private val gateau = recipe("Gâteau", servings = 6, ingredient("farine", 200.0, UnitCode.G))

    private class FakeShoppingRepository : ShoppingRepository {
        val lists = MutableStateFlow<List<ShoppingList>>(emptyList())
        val items = MutableStateFlow<Map<ShoppingItemId, ShoppingItem>>(emptyMap())

        override fun observeLists(): Flow<List<ShoppingList>> = lists

        override fun observeItems(listId: ShoppingListId): Flow<List<ShoppingItem>> =
            items.map { all -> all.values.filter { it.listId == listId } }

        override suspend fun saveItems(items: List<ShoppingItem>) {
            this.items.value = this.items.value + items.associateBy { it.id }
        }

        override suspend fun setChecked(itemId: ShoppingItemId, checked: Boolean) {
            val item = items.value.getValue(itemId)
            items.value = items.value + (itemId to item.copy(isChecked = checked))
        }

        override suspend fun createList(name: String): ShoppingList {
            val list = ShoppingList(UUID.randomUUID(), UUID.randomUUID(), name, Instant.EPOCH, Instant.EPOCH)
            lists.value = lists.value + list
            return list
        }

        override suspend fun deleteItems(ids: List<ShoppingItemId>) {
            items.value = items.value - ids.toSet()
        }

        override suspend fun deleteList(id: ShoppingListId) {
            lists.value = lists.value.filterNot { it.id == id }
        }

        fun named(name: String) = items.value.values.filter { it.normalizedName == name }
    }

    @Test
    fun `premiere synchro, les repas de la semaine partent dans la liste`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        SyncPlanShopping(repo, merger)(list, PlanContribution(), listOf(RecipeSelection(crepes, 4)))

        assertEquals(250.0, repo.named("farine").single().quantity!!, 1e-6)
        assertEquals(4.0, repo.named("oeuf").single().quantity!!, 1e-6)
        assertEquals(1, repo.named("sel").size)
    }

    @Test
    fun `relancer sans changement ne double rien`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val sync = SyncPlanShopping(repo, merger)
        val plan = listOf(RecipeSelection(crepes, 4))
        val first = sync(list, PlanContribution(), plan)
        sync(list, first, plan)

        assertEquals(250.0, repo.named("farine").single().quantity!!, 1e-6)
        assertEquals(1, repo.named("sel").size)
    }

    @Test
    fun `plus de personnes, les quantites suivent sur la meme ligne`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val sync = SyncPlanShopping(repo, merger)
        val first = sync(list, PlanContribution(), listOf(RecipeSelection(crepes, 4)))
        sync(list, first, listOf(RecipeSelection(crepes, 8)))

        assertEquals(500.0, repo.named("farine").single().quantity!!, 1e-6)
        assertEquals(8.0, repo.named("oeuf").single().quantity!!, 1e-6)
    }

    @Test
    fun `repas retire, ses ingredients quittent la liste, ceux d un autre repas restent`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val sync = SyncPlanShopping(repo, merger)
        val both = sync(list, PlanContribution(), listOf(RecipeSelection(crepes, 4), RecipeSelection(gateau, 6)))
        assertEquals(450.0, repo.named("farine").single().quantity!!, 1e-6)

        sync(list, both, listOf(RecipeSelection(gateau, 6)))

        assertEquals(200.0, repo.named("farine").single().quantity!!, 1e-6)
        assertTrue(repo.named("oeuf").isEmpty())
        assertTrue(repo.named("sel").isEmpty())
    }

    @Test
    fun `article coche garde tel quel, seul le complement est ajoute`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val sync = SyncPlanShopping(repo, merger)
        val first = sync(list, PlanContribution(), listOf(RecipeSelection(crepes, 4)))
        val farine = repo.named("farine").single()
        repo.setChecked(farine.id, true)

        sync(list, first, listOf(RecipeSelection(crepes, 6)))

        val lines = repo.named("farine").sortedBy { it.isChecked }
        assertEquals(2, lines.size)
        assertEquals(125.0, lines[0].quantity!!, 1e-6, "complément à acheter")
        assertEquals(250.0, lines[1].quantity!!, 1e-6, "déjà acheté, inchangé")
    }

    @Test
    fun `moins de personnes apres achat, rien n est retire`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val sync = SyncPlanShopping(repo, merger)
        val first = sync(list, PlanContribution(), listOf(RecipeSelection(crepes, 4)))
        repo.setChecked(repo.named("farine").single().id, true)

        sync(list, first, listOf(RecipeSelection(crepes, 2)))

        assertEquals(250.0, repo.named("farine").single().quantity!!, 1e-6)
        assertTrue(repo.named("farine").single().isChecked)
    }

    @Test
    fun `article ajoute depuis une fiche garde sa part quand le planning change`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        AddRecipesToShoppingList(repo, merger)(list, listOf(RecipeSelection(gateau, 6)))
        val sync = SyncPlanShopping(repo, merger)
        val first = sync(list, PlanContribution(), listOf(RecipeSelection(crepes, 4)))
        assertEquals(450.0, repo.named("farine").single().quantity!!, 1e-6)

        sync(list, first, emptyList())

        assertEquals(200.0, repo.named("farine").single().quantity!!, 1e-6)
    }

    @Test
    fun `article saisi a la main jamais touche`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val manuel = AddManualShoppingItem(repo, classifier)(list, "300 g de farine")!!
        val sync = SyncPlanShopping(repo, merger)
        val first = sync(list, PlanContribution(), listOf(RecipeSelection(crepes, 4)))
        sync(list, first, emptyList())

        assertEquals(listOf(manuel), repo.named("farine"))
    }

    @Test
    fun `cle du planning enregistree avant la correction des mots invariables, rien n est double`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val sync = SyncPlanShopping(repo, merger)
        val poelee = recipe("Poêlée", servings = 2, ingredient("champignons de Paris", 200.0, UnitCode.G))
        val plan = listOf(RecipeSelection(poelee, 2))
        val first = sync(list, PlanContribution(), plan)
        // Clé telle qu'enregistrée par une version antérieure (« paris » coupé en « pari »).
        val legacy = first.copy(amounts = first.amounts.mapKeys { it.key.replace("paris", "pari") })
        sync(list, legacy, plan)

        assertEquals(200.0, repo.named("champignon de paris").single().quantity!!, 1e-6)
    }

    private fun ingredient(name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        id = UUID.randomUUID(), position = 0, group = null, quantity = quantity,
        quantityMax = null, unit = unit, name = name, note = null, originalText = null,
        normalizedName = IngredientNameNormalizer.normalize(name)
    )

    private fun recipe(title: String, servings: Int, vararg ingredients: Ingredient) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = title, description = null, servings = servings,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = ingredients.toList(), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )
}
