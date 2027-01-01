package com.smartrecipes.shared.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.config.DeterministicIds
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.RecipeEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.PendingWriteQueue
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.time.TrustedClock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class UserStateRepositoryRoomTest {

    private lateinit var db: SmartRecipesDatabase
    private lateinit var repo: UserStateRepositoryImpl
    private val owner = UUID.fromString("11111111-1111-4111-8111-111111111111")
    private val recipeId = UUID.fromString("22222222-2222-4222-8222-222222222222")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java
        ).allowMainThreadQueries().build()

        val clock = TrustedClock(wallClock = { 1_000_000L })
        val writer = LocalWriter(db, PendingWriteQueue(db.pendingWriteDao()), clock)
        repo = UserStateRepositoryImpl(
            stateDao = db.userRecipeStateDao(),
            cookEventDao = db.cookEventDao(),
            recipeDao = db.recipeDao(),
            localWriter = writer,
            currentUser = object : CurrentUserProvider {
                override fun currentUserId() = owner
            }
        )
        runBlocking {
            db.recipeDao().upsert(
                RecipeEntity(
                    id = recipeId.toString(), ownerId = owner.toString(), visibility = "PRIVATE",
                    origin = "CREATED", forkedFromId = null, sourceUrl = null, sourceUrlNormalized = null,
                    sourceName = null, title = "R", description = null, servings = null, prepTimeMin = null,
                    cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null,
                    imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptyList(),
                    language = null, cookedCount = 0, createdAt = 1, updatedAt = 1, deletedAt = null
                )
            )
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `setFavorite cree la ligne d'etat avec l'id deterministe et enfile ENSURE_THEN_PATCH`() = runBlocking {
        repo.setFavorite(recipeId, true)

        val expectedId = DeterministicIds.userRecipeState(owner, recipeId).toString()
        val state = db.userRecipeStateDao().findById(expectedId)
        assertNotNull(state)
        assertTrue(state!!.isFavorite)

        val pending = db.pendingWriteDao().allOrdered()
        val entry = pending.first { it.tableName == SyncTable.USER_RECIPE_STATE }
        assertEquals(WriteOp.ENSURE_THEN_PATCH, entry.op)
        assertEquals(expectedId, entry.rowId)
        assertTrue(entry.payload.contains("is_favorite"))
        assertTrue(entry.payload.contains("owner_id"))
    }

    @Test
    fun `setPinned epingle puis desepingle, et envoie la date ou null`() = runBlocking {
        val at = Instant.parse("2027-01-01T18:00:00Z")
        repo.setFavorite(recipeId, true)
        repo.setPinned(recipeId, at)
        assertEquals(at, repo.observe(recipeId).first()!!.pinnedAt)
        val pinned = db.pendingWriteDao().allOrdered().single { it.tableName == SyncTable.USER_RECIPE_STATE }
        assertTrue(pinned.payload.contains("\"pinned_at\":\"2027-01-01T18:00:00Z\""))
        assertTrue(pinned.payload.contains("is_favorite"))

        repo.setPinned(recipeId, null)
        val state = repo.observe(recipeId).first()!!
        assertEquals(null, state.pinnedAt)
        assertTrue(state.isFavorite)
        val unpinned = db.pendingWriteDao().allOrdered().single { it.tableName == SyncTable.USER_RECIPE_STATE }
        assertTrue(unpinned.payload.contains("\"pinned_at\":null"))
    }

    @Test
    fun `markCooked incremente cooked_count localement et enfile cook_event + etat`() = runBlocking {
        repo.markCooked(recipeId)

        val recipe = db.recipeDao().findById(recipeId.toString())
        assertEquals(1, recipe!!.cookedCount)

        val events = repo.observeCookEvents(recipeId).first()
        assertEquals(1, events.size)

        val pending = db.pendingWriteDao().allOrdered()
        assertTrue(pending.any { it.tableName == SyncTable.COOK_EVENTS && it.op == WriteOp.UPSERT })
        assertTrue(pending.any { it.tableName == SyncTable.USER_RECIPE_STATE && it.op == WriteOp.ENSURE_THEN_PATCH })
    }

    @Test
    fun `setPersonalRating puis setPersonalNotes coalescent sur la meme ligne`() = runBlocking {
        repo.setPersonalRating(recipeId, 5)
        repo.setPersonalNotes(recipeId, "Excellent")

        val expectedId = DeterministicIds.userRecipeState(owner, recipeId).toString()
        val state = db.userRecipeStateDao().findById(expectedId)!!
        assertEquals(5, state.personalRating)
        assertEquals("Excellent", state.personalNotes)

        // Une seule ligne en attente pour user_recipe_state (coalescence).
        val count = db.pendingWriteDao().allOrdered().count { it.tableName == SyncTable.USER_RECIPE_STATE }
        assertEquals(1, count)
    }
}
