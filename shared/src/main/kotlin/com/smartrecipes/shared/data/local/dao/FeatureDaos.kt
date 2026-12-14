package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartrecipes.shared.data.local.entity.CollectionEntity
import com.smartrecipes.shared.data.local.entity.CollectionRecipeEntity
import com.smartrecipes.shared.data.local.entity.CookEventEntity
import com.smartrecipes.shared.data.local.entity.ProfileEntity
import com.smartrecipes.shared.data.local.entity.ShoppingItemEntity
import com.smartrecipes.shared.data.local.entity.ShoppingListEntity
import com.smartrecipes.shared.data.local.entity.UserPreferencesEntity
import kotlinx.coroutines.flow.Flow

/** Historique « réalisée le… » (design §11.3). */
@Dao
interface CookEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: CookEventEntity)

    @Query(
        "SELECT * FROM cook_events WHERE recipe_id = :recipeId AND deleted_at IS NULL " +
            "ORDER BY cooked_at DESC"
    )
    fun observeByRecipe(recipeId: String): Flow<List<CookEventEntity>>

    @Query("DELETE FROM cook_events WHERE id = :id")
    suspend fun deleteById(id: String)
}

/** Collections et appartenance (design §11.4). */
@Dao
interface CollectionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(collection: CollectionEntity)

    @Query("SELECT * FROM collections WHERE deleted_at IS NULL ORDER BY position ASC")
    fun observeAll(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections WHERE id = :id AND deleted_at IS NULL")
    suspend fun findById(id: String): CollectionEntity?

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun delete(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLink(link: CollectionRecipeEntity)

    @Query("SELECT * FROM collection_recipes WHERE id = :id")
    suspend fun findLink(id: String): CollectionRecipeEntity?

    @Query(
        "SELECT * FROM collection_recipes WHERE collection_id = :collectionId " +
            "AND deleted_at IS NULL ORDER BY position ASC"
    )
    fun observeLinks(collectionId: String): Flow<List<CollectionRecipeEntity>>

    @Query("SELECT * FROM collection_recipes WHERE deleted_at IS NULL ORDER BY position ASC")
    fun observeAllLinks(): Flow<List<CollectionRecipeEntity>>

    @Query("SELECT MAX(position) FROM collections WHERE deleted_at IS NULL")
    suspend fun maxPosition(): Double?

    @Query("DELETE FROM collection_recipes WHERE id = :id")
    suspend fun deleteLink(id: String)
}

/** Listes de courses et articles (design §11.6). */
@Dao
interface ShoppingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertList(list: ShoppingListEntity)

    // S28 : la liste de la famille d'abord (écrans, widget et montre prennent la première).
    @Query("SELECT * FROM shopping_lists WHERE deleted_at IS NULL ORDER BY household_id IS NULL, created_at ASC")
    fun observeLists(): Flow<List<ShoppingListEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: ShoppingItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<ShoppingItemEntity>)

    @Query(
        "SELECT * FROM shopping_items WHERE list_id = :listId AND deleted_at IS NULL " +
            "ORDER BY aisle ASC, name ASC"
    )
    fun observeItems(listId: String): Flow<List<ShoppingItemEntity>>

    @Query("SELECT * FROM shopping_items WHERE id = :id AND deleted_at IS NULL")
    suspend fun findItem(id: String): ShoppingItemEntity?

    @Query("DELETE FROM shopping_lists WHERE id = :id")
    suspend fun deleteList(id: String)

    @Query("DELETE FROM shopping_items WHERE id = :id")
    suspend fun deleteItem(id: String)

    @Query("UPDATE shopping_items SET deleted_at = :at, updated_at = :at WHERE id = :id")
    suspend fun softDeleteItem(id: String, at: Long)

    @Query("UPDATE shopping_lists SET deleted_at = :at, updated_at = :at WHERE id = :id")
    suspend fun softDeleteList(id: String, at: Long)

    @Query("UPDATE shopping_items SET is_checked = :checked, updated_at = :updatedAt WHERE id = :id")
    suspend fun setChecked(id: String, checked: Boolean, updatedAt: Long)
}

/** Préférences synchronisées (une ligne par utilisateur), design §13.1. */
@Dao
interface PreferencesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(prefs: UserPreferencesEntity)

    /**
     * Toutes les lignes : le dépôt garde celle de l'utilisateur courant. Corrigé le 2026-11-08 : « LIMIT 1 »
     * renvoyait la première ligne venue (ancien invité, autre compte) ; « Mon frigo » affichait alors
     * une autre liste que celle où il écrivait, et ajouts et photos semblaient sans effet.
     */
    @Query("SELECT * FROM user_preferences WHERE deleted_at IS NULL")
    fun observeAll(): Flow<List<UserPreferencesEntity>>

    @Query("SELECT * FROM user_preferences WHERE owner_id = :ownerId AND deleted_at IS NULL")
    suspend fun find(ownerId: String): UserPreferencesEntity?

    /** Déconnexion : la copie locale disparaît, la ligne du compte reste sur le serveur. */
    @Query("DELETE FROM user_preferences")
    suspend fun clear()
}

/** Profil public minimal (une ligne), design §13.1. */
@Dao
interface ProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)

    @Query("SELECT * FROM profiles WHERE deleted_at IS NULL LIMIT 1")
    fun observe(): Flow<ProfileEntity?>

    @Query("SELECT * FROM profiles WHERE id = :id AND deleted_at IS NULL")
    suspend fun find(id: String): ProfileEntity?

    /** Le sien et ceux des membres de ses cercles (S28). */
    @Query("SELECT * FROM profiles WHERE deleted_at IS NULL")
    fun observeAll(): Flow<List<ProfileEntity>>
}
