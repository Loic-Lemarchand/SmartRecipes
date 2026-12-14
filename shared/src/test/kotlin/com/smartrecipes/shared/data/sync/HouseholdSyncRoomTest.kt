package com.smartrecipes.shared.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.auth.SessionBlobStore
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.HouseholdMemberEntity
import com.smartrecipes.shared.data.local.entity.MealPlanEntryEntity
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.ShoppingItemEntity
import com.smartrecipes.shared.data.local.entity.ShoppingListEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.repository.ShoppingRepositoryImpl
import com.smartrecipes.shared.domain.time.TrustedClock
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Partage (S28) côté appareil : la copie locale garde la liste et le planning de SA famille (écrits
 * aussi par les autres), les efface au départ, et la liste de la famille passe devant.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class HouseholdSyncRoomTest {

    private lateinit var db: SmartRecipesDatabase
    private lateinit var wiper: LocalDataWiper

    private val me = "11111111-1111-4111-8111-111111111111"
    private val alice = "22222222-2222-4222-8222-222222222222"
    private val family = "33333333-3333-4333-8333-333333333333"

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SmartRecipesDatabase::class.java
        ).allowMainThreadQueries().build()
        wiper = LocalDataWiper(db, SyncCursorStore(db.syncCursorDao()), NoSession)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `le nettoyage garde la liste et le planning de la famille et ses ecritures`() = runBlocking {
        joinFamily()
        familyData()
        // Bob coche un article d'Alice : l'écriture porte l'owner_id d'Alice mais le compte de Bob.
        db.pendingWriteDao().insert(write("shopping_items", "item-alice", alice, account = me))
        // Écriture d'un autre compte (ancienne session) : retirée.
        db.pendingWriteDao().insert(write("recipes", "r-x", alice, account = alice))

        wiper.purgeForeign(me)

        assertEquals(1, db.shoppingDao().observeLists().first().size)
        assertEquals(1, db.shoppingDao().observeItems("list-family").first().size)
        assertEquals(1, db.mealPlanDao().observeEntries(me, family, "2000-01-01").first().size)
        assertEquals(listOf("item-alice"), db.pendingWriteDao().allOrdered().map { it.rowId })
    }

    @Test
    fun `un autre compte ne garde rien de la famille`() = runBlocking {
        joinFamily()
        familyData()

        wiper.purgeForeign("44444444-4444-4444-8444-444444444444")

        assertEquals(0, db.shoppingDao().observeLists().first().size)
        assertNull(db.mealPlanDao().findEntry("meal-alice"))
        assertNull(db.householdDao().findMember("m-me"))
    }

    @Test
    fun `apres un depart la liste et le planning de la famille disparaissent`() = runBlocking {
        joinFamily()
        familyData()
        db.pendingWriteDao().insert(write("shopping_items", "item-alice", alice, account = me))
        db.householdDao().deleteMember("m-me")

        val removed = wiper.purgeDepartedFamilies(me)

        assertEquals(4, removed)
        assertEquals(0, db.shoppingDao().observeLists().first().size)
        assertNull(db.mealPlanDao().findEntry("meal-alice"))
        assertEquals(0, db.pendingWriteDao().allOrdered().size)
    }

    @Test
    fun `la liste de la famille passe devant la liste perso et n'est jamais fusionnee`() = runBlocking {
        val mine = "55555555-5555-4555-8555-555555555555"
        val shared = "66666666-6666-4666-8666-666666666666"
        db.shoppingDao().upsertList(ShoppingListEntity(mine, me, "Perso", 1, 1, null))
        db.shoppingDao().upsertList(ShoppingListEntity(shared, alice, "Famille", 5, 5, null, family))
        val repo = ShoppingRepositoryImpl(
            dao = db.shoppingDao(),
            localWriter = LocalWriter(db, PendingWriteQueue(db.pendingWriteDao()), TrustedClock(wallClock = { 10L })),
            currentUser = object : CurrentUserProvider {
                override fun currentUserId(): UUID = UUID.fromString(me)
            }
        )

        val kept = EnsureShoppingList(repo)()

        assertEquals(shared, kept?.id.toString())
        assertEquals(listOf("Famille"), repo.observeLists().first().map { it.name })
    }

    @Test
    fun `une ecriture note le compte connecte`() = runBlocking {
        val queue = PendingWriteQueue(db.pendingWriteDao(), currentAccount = { me })
        queue.enqueue("shopping_items", "i1", WriteOp.PATCH, """{"owner_id":"$alice"}""", 1L)

        val write = db.pendingWriteDao().allOrdered().single()
        assertEquals(me, write.accountId)
        assertEquals(me, PendingOwner.of(write))
        assertEquals(alice, PendingOwner.of(write.copy(accountId = null)))
    }

    private suspend fun joinFamily() {
        db.householdDao().upsertMember(HouseholdMemberEntity("m-me", family, me, "FAMILY", "MEMBER", 1, 1, null))
        db.householdDao().upsertMember(HouseholdMemberEntity("m-alice", family, alice, "FAMILY", "OWNER", 1, 1, null))
    }

    private suspend fun familyData() {
        db.shoppingDao().upsertList(ShoppingListEntity("list-family", alice, "Courses", 1, 1, null, family))
        db.shoppingDao().upsertItem(
            ShoppingItemEntity(
                id = "item-alice", listId = "list-family", ownerId = alice, name = "Lait", normalizedName = "lait",
                quantity = null, unit = null, aisle = "DAIRY", isChecked = false, isManual = true, inPantry = false,
                note = null, sourceRecipeIds = emptyList(), createdAt = 1, updatedAt = 1, deletedAt = null
            )
        )
        db.mealPlanDao().upsertEntry(
            MealPlanEntryEntity("meal-alice", alice, family, "2026-12-09", "r1", "Gratin", 4, 0.0, 1, 1, null)
        )
    }

    private fun write(table: String, row: String, owner: String, account: String?) = PendingWriteEntity(
        tableName = table,
        rowId = row,
        op = WriteOp.PATCH,
        payload = """{"id":"$row","owner_id":"$owner"}""",
        updatedAt = 1,
        accountId = account
    )

    private object NoSession : SessionBlobStore {
        override suspend fun read(): ByteArray? = null
        override suspend fun write(bytes: ByteArray) = Unit
        override suspend fun clear() = Unit
    }
}
