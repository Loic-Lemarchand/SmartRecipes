package com.smartrecipes.shared.domain.usecase.shopping

import com.smartrecipes.shared.domain.model.Aisle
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
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Tests des use cases de liste de courses (design §11.6). */
class ShoppingUseCasesTest {

    private val classifier = AisleClassifier.fromResources()
    private val merger = ShoppingListMerger(classifier)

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
            val list = ShoppingList(UUID.randomUUID(), OWNER, name, Instant.EPOCH, Instant.EPOCH)
            lists.value = lists.value + list
            return list
        }

        override suspend fun deleteItems(ids: List<ShoppingItemId>) {
            items.value = items.value - ids.toSet()
        }

        override suspend fun deleteList(id: ShoppingListId) {
            lists.value = lists.value.filterNot { it.id == id }
        }
    }

    @Test
    fun `cree Ma liste une seule fois`() = runTest {
        val repo = FakeShoppingRepository()
        val ensure = EnsureShoppingList(repo)
        val first = ensure()
        val second = ensure()
        assertEquals(EnsureShoppingList.DEFAULT_NAME, first?.name)
        assertEquals(first?.id, second?.id)
        assertEquals(1, repo.lists.value.size)
    }

    @Test
    fun `listes en double fusionnees dans la plus ancienne`() = runTest {
        val repo = FakeShoppingRepository()
        val oldest = repo.createList("Ma liste")
        val duplicate = repo.createList("Ma liste")
        AddManualShoppingItem(repo, classifier)(oldest, "lait")!!
        val pain = AddManualShoppingItem(repo, classifier)(duplicate, "pain")!!

        val kept = EnsureShoppingList(repo)()

        assertEquals(oldest.id, kept?.id)
        assertEquals(listOf(oldest.id), repo.lists.value.map { it.id })
        // Tout est sur la plus ancienne ; l'article déplacé est une copie (nouvel identifiant).
        val all = repo.items.value.values
        assertEquals(setOf(oldest.id), all.map { it.listId }.toSet())
        assertEquals(2, all.size)
        assertFalse(pain.id in repo.items.value, "l'original est supprimé")
    }

    @Test
    fun `deux recettes cumulent la farine sur une seule ligne`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val add = AddRecipesToShoppingList(repo, merger)

        add(list, listOf(selection(ingredient("farine", 200.0, UnitCode.G))))
        add(list, listOf(selection(ingredient("farine", 300.0, UnitCode.G))))

        val items = repo.items.value.values.toList()
        assertEquals(1, items.size)
        assertEquals(500.0, items.single().quantity!!, 1e-9)
        assertEquals(UnitCode.G, items.single().unit)
        assertEquals(2, items.single().sourceRecipeIds.size)
    }

    @Test
    fun `un article deja coche recoit une nouvelle ligne pour le complement`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val add = AddRecipesToShoppingList(repo, merger)

        add(list, listOf(selection(ingredient("lait", 500.0, UnitCode.ML))))
        val first = repo.items.value.values.single()
        repo.setChecked(first.id, true)
        add(list, listOf(selection(ingredient("lait", 250.0, UnitCode.ML))))

        val items = repo.items.value.values.sortedBy { it.isChecked }
        assertEquals(2, items.size)
        assertEquals(250.0, items[0].quantity!!, 1e-9)
        assertTrue(items[1].isChecked)
        assertNotEquals(items[0].id, items[1].id)
    }

    @Test
    fun `un article manuel n est jamais fusionne`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        AddManualShoppingItem(repo, classifier)(list, "  tomates ")
        AddRecipesToShoppingList(repo, merger)(list, listOf(selection(ingredient("tomates", 3.0, UnitCode.PIECE))))

        val items = repo.items.value.values.toList()
        assertEquals(2, items.size)
        val manual = items.single { it.isManual }
        assertEquals("tomates", manual.name)
        assertNull(manual.quantity)
        assertEquals(Aisle.PRODUCE, manual.aisle)
    }

    @Test
    fun `un article manuel separe quantite, unite et nom`() = runTest {
        // Essai sur émulateur : « 2 citrons » restait un nom entier, sans quantité.
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val citrons = AddManualShoppingItem(repo, classifier)(list, "2 citrons")!!
        assertEquals("citrons", citrons.name)
        assertEquals(2.0, citrons.quantity!!, 1e-9)
        val farine = AddManualShoppingItem(repo, classifier)(list, "500 g de farine")!!
        assertEquals("farine", farine.name)
        assertEquals(UnitCode.G, farine.unit)
        // Unité hors catalogue : la saisie reste entière.
        val yaourts = AddManualShoppingItem(repo, classifier)(list, "2 pots de yaourt")!!
        assertEquals("2 pots de yaourt", yaourts.name)
        assertNull(yaourts.quantity)
    }

    @Test
    fun `un article manuel vide est ignore`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        assertNull(AddManualShoppingItem(repo, classifier)(list, "   "))
        assertTrue(repo.items.value.isEmpty())
    }

    @Test
    fun `les portions mettent les quantites a l echelle`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val recipe = recipe(ingredient("sucre", 100.0, UnitCode.G), servings = 4)
        AddRecipesToShoppingList(repo, merger)(list, listOf(RecipeSelection(recipe, servings = 8)))
        assertEquals(200.0, repo.items.value.values.single().quantity!!, 1e-9)
    }

    private fun ingredient(name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        id = UUID.randomUUID(), position = 0, group = null, quantity = quantity,
        quantityMax = null, unit = unit, name = name, note = null, originalText = null,
        normalizedName = IngredientNameNormalizer.normalize(name)
    )

    private fun selection(ingredient: Ingredient, servings: Int = 4) =
        RecipeSelection(recipe(ingredient, servings), servings)

    private fun recipe(ingredient: Ingredient, servings: Int) = Recipe(
        id = UUID.randomUUID(), ownerId = OWNER,
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = "R", description = null, servings = servings,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = listOf(ingredient), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `modifier un article - quantite, unite et nom relus, rayon recalcule si le nom change`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val farine = AddManualShoppingItem(repo, classifier)(list, "200 g de farine")!!
        assertEquals("200 g farine", EditShoppingItem.editText(farine))

        val citrons = EditShoppingItem(repo, classifier)(farine, "3 citrons", Instant.EPOCH.plusSeconds(60))!!
        assertEquals("citrons", citrons.name)
        assertEquals(3.0, citrons.quantity!!, 1e-9)
        assertNull(citrons.unit)
        assertEquals(Aisle.PRODUCE, citrons.aisle)
        assertTrue(citrons.isManual)
        assertEquals(citrons, repo.items.value.getValue(farine.id))
        assertEquals(1, repo.items.value.size)
    }

    @Test
    fun `modifier un article - texte propose relu a l identique`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        listOf("2 citrons", "500 g de farine", "1,5 kg de pommes", "2 pots de yaourt", "sel").forEach { text ->
            val item = AddManualShoppingItem(repo, classifier)(list, text)!!
            val again = EditShoppingItem(repo, classifier)(item, EditShoppingItem.editText(item))!!
            assertEquals(item.name, again.name, text)
            assertEquals(item.quantity, again.quantity, text)
            assertEquals(item.unit, again.unit, text)
            assertEquals(item.aisle, again.aisle, text)
        }
    }

    @Test
    fun `modifier un article - saisie vide ignoree`() = runTest {
        val repo = FakeShoppingRepository()
        val list = repo.createList("Ma liste")
        val item = AddManualShoppingItem(repo, classifier)(list, "sel")!!
        assertNull(EditShoppingItem(repo, classifier)(item, "   "))
        assertEquals(item, repo.items.value.getValue(item.id))
    }

    private companion object {
        val OWNER: UUID = UUID.fromString("00000000-0000-0000-0000-000000000009")
    }
}
