package com.smartrecipes.shared.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.UserPreferencesEntity
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.PendingWriteQueue
import com.smartrecipes.shared.data.sync.SyncCursor
import com.smartrecipes.shared.data.sync.SyncCursorStore
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.time.TrustedClock
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « Mon frigo » dans les préférences synchronisées : écriture, coalescence, déconnexion. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class PreferencesFridgeRoomTest {

    private lateinit var db: SmartRecipesDatabase
    private lateinit var repo: PreferencesRepositoryImpl
    private lateinit var cursors: SyncCursorStore
    private val owner = UUID.fromString("11111111-1111-4111-8111-111111111111")
    private var signedIn: UUID? = owner
    private var now = 1_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java
        ).allowMainThreadQueries().build()
        val writer = LocalWriter(db, PendingWriteQueue(db.pendingWriteDao()), TrustedClock(wallClock = { now++ }))
        cursors = SyncCursorStore(db.syncCursorDao())
        repo = PreferencesRepositoryImpl(
            dao = db.preferencesDao(),
            localWriter = writer,
            currentUser = object : CurrentUserProvider {
                override fun currentUserId() = signedIn
            },
            cursors = cursors
        )
    }

    @After
    fun tearDown() = db.close()

    private fun storedRow() = UserPreferencesEntity(
        ownerId = owner.toString(), unitSystem = "IMPERIAL", language = "en", defaultServings = 6,
        dietFlags = emptyList(), pantryStaples = emptyList(), smartCollectionsEnabled = true,
        clipboardImportEnabled = true, updatedAt = 1, deletedAt = null
    )

    private fun pendingPayload(): JsonObject = runBlocking {
        val write = db.pendingWriteDao().allOrdered().single { it.tableName == SyncTable.USER_PREFERENCES }
        Json.decodeFromString(JsonObject.serializer(), write.payload)
    }

    @Test
    fun `le frigo est enregistre et envoye avec les autres preferences`() = runBlocking {
        db.preferencesDao().upsert(storedRow())

        repo.updateFridge { it + "oeufs" + "tomates" }

        assertEquals(listOf("oeufs", "tomates"), repo.observePreferences().first().fridgeItems)
        val payload = pendingPayload()
        assertEquals(listOf("oeufs", "tomates"), payload["fridge_items"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("IMPERIAL", payload["unit_system"]!!.jsonPrimitive.content)
        assertEquals("6", payload["default_servings"]!!.jsonPrimitive.content)
    }

    @Test
    fun `changer les unites garde le frigo dans l envoi en attente`() = runBlocking {
        db.preferencesDao().upsert(storedRow())
        repo.updateFridge { listOf("lait") }

        val prefs = repo.observePreferences().first()
        // Valeur périmée côté appelant : le frigo de la base doit l'emporter.
        repo.update(prefs.copy(unitSystem = UnitSystem.METRIC, fridgeItems = emptyList()))

        assertEquals(listOf("lait"), repo.observePreferences().first().fridgeItems)
        val payload = pendingPayload()
        assertEquals("METRIC", payload["unit_system"]!!.jsonPrimitive.content)
        assertEquals(listOf("lait"), payload["fridge_items"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `sans ligne locale seul le frigo est envoye`() = runBlocking {
        repo.updateFridge { listOf("beurre") }

        val payload = pendingPayload()
        assertTrue("fridge_items" in payload)
        assertFalse("unit_system" in payload)
        assertFalse("default_servings" in payload)
    }

    @Test
    fun `sans utilisateur rien n est ecrit`() = runBlocking {
        signedIn = null

        assertNull(repo.updateFridge { listOf("beurre") })
        assertTrue(db.pendingWriteDao().allOrdered().isEmpty())
    }

    @Test
    fun `les limites de la base sont respectees`() = runBlocking {
        val items = repo.updateFridge { (1..250).map { "a".repeat(100) + it } }!!

        assertEquals(PreferencesRepositoryImpl.MAX_FRIDGE_ITEMS, items.size)
        assertTrue(items.all { it.length <= PreferencesRepositoryImpl.MAX_FRIDGE_ITEM_LENGTH })
    }

    @Test
    fun `la deconnexion efface la copie locale et fait relire le compte`() = runBlocking {
        db.preferencesDao().upsert(storedRow().copy(fridgeItems = listOf("oeufs")))
        cursors.set(SyncTable.USER_PREFERENCES, SyncCursor(5_000L, owner.toString(), 5_000L))

        repo.clearLocalCopy()

        assertNull(db.preferencesDao().find(owner.toString()))
        assertEquals(SyncCursor.initial(), cursors.get(SyncTable.USER_PREFERENCES))
        assertTrue(repo.observePreferences().first().fridgeItems.isEmpty())
    }

    @Test
    fun `le frigo affiche est celui du compte courant, pas une ligne laissee par une autre session`() = runBlocking {
        // Ligne d'un ancien invité, plus ancienne et « première » pour SQLite.
        db.preferencesDao().upsert(
            storedRow().copy(ownerId = "00000000-0000-4000-8000-000000000001", fridgeItems = listOf("vieux reste"))
        )
        assertEquals(emptyList<String>(), repo.observePreferences().first().fridgeItems)

        repo.updateFridge { it + "tomates" }

        assertEquals(listOf("tomates"), repo.observePreferences().first().fridgeItems)
    }
}
