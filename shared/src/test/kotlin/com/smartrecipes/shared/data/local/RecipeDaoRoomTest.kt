package com.smartrecipes.shared.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.data.local.entity.RecipeEntity
import com.smartrecipes.shared.data.local.entity.RecipeFtsEntity
import com.smartrecipes.shared.data.local.library.CookedFilter
import com.smartrecipes.shared.data.local.library.LibraryFilter
import com.smartrecipes.shared.data.local.library.LibraryQueryBuilder
import com.smartrecipes.shared.data.local.library.LibrarySort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests Room sous Robolectric (design §7.1, §11.1) : filtre `deleted_at IS NULL`, recherche FTS
 * et exécution de la requête de bibliothèque (filtres combinés et tris).
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class RecipeDaoRoomTest {

    private lateinit var db: SmartRecipesDatabase

    private fun recipe(
        id: String,
        title: String,
        ownerId: String = "owner-1",
        updatedAt: Long = 1_000,
        deletedAt: Long? = null,
        totalTime: Int? = null,
        cookedCount: Int = 0,
        difficulty: String? = null,
        tags: List<String> = emptyList(),
    ) = RecipeEntity(
        id = id,
        ownerId = ownerId,
        visibility = "PRIVATE",
        origin = "CREATED",
        forkedFromId = null,
        sourceUrl = null,
        sourceUrlNormalized = null,
        sourceName = null,
        title = title,
        description = null,
        servings = null,
        prepTimeMin = null,
        cookTimeMin = null,
        totalTimeMin = totalTime,
        difficulty = difficulty,
        cuisine = null,
        imagePath = null,
        thumbPath = null,
        tags = tags,
        dietFlags = emptyList(),
        language = null,
        cookedCount = cookedCount,
        createdAt = 500,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `les lectures excluent les recettes supprimees`() = runBlocking {
        val dao = db.recipeDao()
        dao.upsert(recipe("a", "Vivante"))
        dao.upsert(recipe("b", "Supprimée", deletedAt = 2_000))

        assertNull(dao.findById("b"))
        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals("a", all.first().id)
    }

    @Test
    fun `recherche FTS insensible aux accents`() = runBlocking {
        val dao = db.recipeDao()
        val ftsDao = db.recipeFtsDao()
        dao.upsert(recipe("a", "Crème brûlée"))

        val rowId = ftsDao.ensureRowId("a")
        ftsDao.upsertFts(
            RecipeFtsEntity(rowId = rowId, title = "Crème brûlée", ingredients = "crème sucre", tags = ""),
        )

        // Requête sans accents doit retrouver la recette (remove_diacritics=2).
        val result = dao.searchFts("creme")
        assertEquals(1, result.size)
        assertEquals("a", result.first().id)
    }

    @Test
    fun `requete bibliotheque filtre par temps et trie par titre`() = runBlocking {
        val dao = db.recipeDao()
        dao.upsert(recipe("a", "Zebre", totalTime = 20, updatedAt = 100))
        dao.upsert(recipe("b", "Avion", totalTime = 90, updatedAt = 200))
        dao.upsert(recipe("c", "Banane", totalTime = 10, updatedAt = 300))

        val filter = LibraryFilter(maxTotalTimeMin = 30, sort = LibrarySort.ALPHABETICAL)
        val query = LibraryQueryBuilder.build(filter, "owner-1")
        val result = dao.queryLibrary(query).first()

        // Seules a (20) et c (10) passent le filtre <= 30 ; triées alphabétiquement.
        assertEquals(listOf("Banane", "Zebre"), result.map { it.title })
    }

    @Test
    fun `requete bibliotheque filtre les favoris via l'etat personnel`() = runBlocking {
        val dao = db.recipeDao()
        val stateDao = db.userRecipeStateDao()
        dao.upsert(recipe("a", "Favorite"))
        dao.upsert(recipe("b", "Ordinaire"))
        stateDao.upsert(
            com.smartrecipes.shared.data.local.entity.UserRecipeStateEntity(
                id = "st-a",
                ownerId = "owner-1",
                recipeId = "a",
                isFavorite = true,
                personalRating = null,
                personalNotes = null,
                lastCookedAt = null,
                cookingActive = false,
                cookingStep = null,
                cookingServings = null,
                checkedIngredientIds = emptyList(),
                updatedAt = 1_000,
                deletedAt = null,
            ),
        )

        val filter = LibraryFilter(favoritesOnly = true, cooked = CookedFilter.ANY)
        val query = LibraryQueryBuilder.build(filter, "owner-1")
        val result = dao.queryLibrary(query).first()

        assertEquals(1, result.size)
        assertEquals("a", result.first().id)
        assertTrue(result.all { it.title == "Favorite" })
    }
}
