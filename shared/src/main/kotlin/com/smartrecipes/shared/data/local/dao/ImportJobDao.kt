package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartrecipes.shared.data.local.entity.ImportJobEntity
import kotlinx.coroutines.flow.Flow

/** Recettes « en cuisson » : imports analysés en arrière-plan (local, jamais synchronisé). */
@Dao
interface ImportJobDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: ImportJobEntity)

    @Query("SELECT * FROM import_jobs WHERE id = :id")
    suspend fun find(id: String): ImportJobEntity?

    @Query("SELECT * FROM import_jobs WHERE id = :id")
    fun observe(id: String): Flow<ImportJobEntity?>

    @Query("SELECT * FROM import_jobs ORDER BY created_at DESC")
    fun observeAll(): Flow<List<ImportJobEntity>>

    @Query(
        "UPDATE import_jobs SET status = :status, error_code = :errorCode, result_recipe_id = :recipeId, " +
            "updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun update(id: String, status: String, errorCode: String?, recipeId: String?, updatedAt: Long)

    @Query("DELETE FROM import_jobs WHERE id = :id")
    suspend fun delete(id: String)

    /** Dernière tâche de [recipeId] marquée [code] (analyse locale à améliorer). */
    @Query(
        "SELECT * FROM import_jobs WHERE result_recipe_id = :recipeId AND error_code = :code " +
            "ORDER BY updated_at DESC LIMIT 1"
    )
    fun observeByRecipe(recipeId: String, code: String): Flow<ImportJobEntity?>

    @Query(
        "UPDATE import_jobs SET error_code = NULL, updated_at = :updatedAt " +
            "WHERE result_recipe_id = :recipeId AND error_code = :code"
    )
    suspend fun clearCode(recipeId: String, code: String, updatedAt: Long)
}
