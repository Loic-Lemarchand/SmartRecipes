package com.smartrecipes.shared.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.PendingWriteQueue
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.time.TrustedClock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** L'enregistrement d'une recette écrit et met en file ses ingrédients et étapes (design §7.2). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class RecipeRepositorySaveRoomTest {

    private lateinit var db: SmartRecipesDatabase
    private lateinit var repo: RecipeRepositoryImpl
    private val owner = UUID.fromString("11111111-1111-4111-8111-111111111111")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java
        ).allowMainThreadQueries().build()
        var now = 1_000_000L
        val writer = LocalWriter(db, PendingWriteQueue(db.pendingWriteDao()), TrustedClock(wallClock = { now++ }))
        repo = RecipeRepositoryImpl(db.recipeDao(), db.recipeFtsDao(), writer)
    }

    @After
    fun tearDown() = db.close()

    private fun ingredient(position: Int, name: String) = Ingredient(
        id = UUID.randomUUID(), position = position, group = null, quantity = 200.0, quantityMax = null,
        unit = UnitCode.G, name = name, note = null, originalText = null
    )

    private fun recipe(ingredients: List<Ingredient>, steps: List<Step>) = Recipe(
        id = UUID.fromString("22222222-2222-4222-8222-222222222222"), ownerId = owner,
        visibility = Visibility.PRIVATE, origin = Origin.CREATED, forkedFromId = null, sourceUrl = null,
        sourceName = null, title = "Tarte", description = null, servings = 4, prepTimeMin = null,
        cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null, imagePath = null,
        thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = ingredients, steps = steps, cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    @Test
    fun `ingredients et etapes sont stockes et mis en file apres la recette`() = runBlocking {
        val r = recipe(
            listOf(ingredient(0, "farine"), ingredient(1, "beurre")),
            listOf(Step(UUID.randomUUID(), 0, "Mélanger.", null))
        )
        repo.save(r)

        val loaded = repo.observeRecipe(r.id).first()!!
        assertEquals(listOf("farine", "beurre"), loaded.ingredients.map { it.name })
        assertEquals(1, loaded.steps.size)

        val queue = db.pendingWriteDao().allOrdered()
        assertEquals(SyncTable.RECIPES, queue.first().tableName)
        assertEquals(2, queue.count { it.tableName == SyncTable.INGREDIENTS })
        assertEquals(1, queue.count { it.tableName == SyncTable.STEPS })
        val ingredientPayload = queue.first { it.tableName == SyncTable.INGREDIENTS }.payload
        assertTrue(ingredientPayload.contains("\"recipe_id\":\"${r.id}\""))
        assertTrue(ingredientPayload.contains("\"unit\":\"G\""))
    }

    @Test
    fun `un ingredient retire est supprime localement et part en tombstone`() = runBlocking {
        val farine = ingredient(0, "farine")
        val beurre = ingredient(1, "beurre")
        val first = recipe(listOf(farine, beurre), emptyList())
        repo.save(first)
        repo.save(first.copy(ingredients = listOf(farine)))

        val loaded = repo.observeRecipe(first.id).first()!!
        assertEquals(listOf("farine"), loaded.ingredients.map { it.name })
        val tombstone = db.pendingWriteDao().find(SyncTable.INGREDIENTS, beurre.id.toString())!!
        assertTrue(tombstone.payload.contains("\"deleted_at\""))
    }
}
