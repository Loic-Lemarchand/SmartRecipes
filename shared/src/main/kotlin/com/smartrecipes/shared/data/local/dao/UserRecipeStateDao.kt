package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.smartrecipes.shared.data.local.entity.UserRecipeStateEntity
import kotlinx.coroutines.flow.Flow

/**
 * Accès à l'état personnel d'une recette (design §7.1, §11.3). Utilisé par `LocalWriter` pour
 * l'op `ENSURE_THEN_PATCH` : la ligne par défaut est créée (INSERT OR IGNORE) avant l'application
 * des colonnes.
 */
@Dao
interface UserRecipeStateDao {

    @Query("SELECT * FROM user_recipe_state WHERE id = :id AND deleted_at IS NULL")
    suspend fun findById(id: String): UserRecipeStateEntity?

    @Query("SELECT * FROM user_recipe_state WHERE recipe_id = :recipeId AND deleted_at IS NULL")
    fun observeByRecipe(recipeId: String): Flow<UserRecipeStateEntity?>

    /** Tous les états personnels actifs (favoris, réalisées) pour filtrer la bibliothèque. */
    @Query("SELECT * FROM user_recipe_state WHERE deleted_at IS NULL")
    fun observeAll(): Flow<List<UserRecipeStateEntity>>

    /** Crée la ligne par défaut si absente, sans jamais écraser une ligne existante (§7.2). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: UserRecipeStateEntity): Long

    @Update
    suspend fun update(entity: UserRecipeStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserRecipeStateEntity)

    @Query("DELETE FROM user_recipe_state WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM user_recipe_state WHERE recipe_id = :recipeId")
    suspend fun deleteByRecipe(recipeId: String)
}
