package com.smartrecipes.shared.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.PendingWriteQueue
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.shopping.AisleClassifier
import com.smartrecipes.shared.domain.time.TrustedClock
import com.smartrecipes.shared.domain.usecase.shopping.AddManualShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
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

/**
 * Fusion des listes en double avec le VRAI dépôt (Room, file d'écritures et registre des tables).
 * Le 2026-12-07, la suppression d'une liste (PATCH) était refusée par le registre : plantage de
 * « Ajouter aux courses ». Un faux dépôt ne pouvait pas le voir.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ShoppingListMergeRoomTest {

    private lateinit var db: SmartRecipesDatabase
    private lateinit var repo: ShoppingRepositoryImpl
    private val owner = UUID.fromString("11111111-1111-4111-8111-111111111111")
    private var now = 1_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java
        ).allowMainThreadQueries().build()
        val clock = TrustedClock(wallClock = { now })
        repo = ShoppingRepositoryImpl(
            dao = db.shoppingDao(),
            localWriter = LocalWriter(db, PendingWriteQueue(db.pendingWriteDao()), clock),
            currentUser = object : CurrentUserProvider {
                override fun currentUserId() = owner
            }
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `la liste en double est videe dans la plus ancienne puis supprimee`() = runBlocking {
        val oldest = repo.createList("Ma liste")!!
        now += 60_000
        val duplicate = repo.createList("Ma liste")!!
        now += 60_000
        AddManualShoppingItem(repo, AisleClassifier.fromResources())(duplicate, "pain")!!
        now += 60_000

        val kept = EnsureShoppingList(repo)()

        assertEquals(oldest.id, kept?.id)
        assertEquals(listOf(oldest.id), repo.observeLists().first().map { it.id })
        assertEquals(1, repo.observeItems(oldest.id).first().size)
        assertTrue(repo.observeItems(duplicate.id).first().isEmpty())
        val listWrite = db.pendingWriteDao().allOrdered()
            .single { it.tableName == SyncTable.SHOPPING_LISTS && it.rowId == duplicate.id.toString() }
        assertTrue("suppression envoyée au serveur", listWrite.payload.contains("deleted_at"))
        // Liste pas encore envoyée : suppression fusionnée dans sa création (UPSERT) ; sinon PATCH.
        assertTrue(listWrite.op == WriteOp.UPSERT || listWrite.op == WriteOp.PATCH)
    }
}
