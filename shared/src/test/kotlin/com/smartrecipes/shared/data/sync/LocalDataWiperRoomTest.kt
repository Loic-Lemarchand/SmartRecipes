package com.smartrecipes.shared.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.data.auth.InstallationId
import com.smartrecipes.shared.data.auth.SessionBlobStore
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.RecipeEntity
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

private class MemSessionStore : SessionBlobStore {
    var bytes: ByteArray? = byteArrayOf(1, 2, 3)
    override suspend fun read(): ByteArray? = bytes
    override suspend fun write(bytes: ByteArray) {
        this.bytes = bytes
    }
    override suspend fun clear() {
        bytes = null
    }
}

/** Vérifie l'effacement local et la survie de l'InstallationId (design §7.9). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class LocalDataWiperRoomTest {

    private lateinit var db: SmartRecipesDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `wipe vide Room et la session mais conserve l'InstallationId`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()

        // Donnée dans Room.
        db.recipeDao().upsert(
            RecipeEntity(
                id = "r1", ownerId = "u1", visibility = "PRIVATE", origin = "CREATED",
                forkedFromId = null, sourceUrl = null, sourceUrlNormalized = null, sourceName = null,
                title = "Test", description = null, servings = null, prepTimeMin = null,
                cookTimeMin = null, totalTimeMin = null, difficulty = null, cuisine = null,
                imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptyList(),
                language = null, cookedCount = 0, createdAt = 1, updatedAt = 1, deletedAt = null
            )
        )

        // InstallationId créé avant le wipe.
        val installation = InstallationId(context)
        val idBefore = installation.get()

        val sessionStore = MemSessionStore()
        val wiper = LocalDataWiper(db, SyncCursorStore(db.syncCursorDao()), sessionStore)
        wiper.wipe()

        // Room vidé, session effacée.
        assertNull(db.recipeDao().findById("r1"))
        assertNull(sessionStore.read())

        // InstallationId inchangé (jamais effacé par le wiper).
        val idAfter = installation.get()
        assertEquals(idBefore, idAfter)
        assertTrue(true)
    }
}
