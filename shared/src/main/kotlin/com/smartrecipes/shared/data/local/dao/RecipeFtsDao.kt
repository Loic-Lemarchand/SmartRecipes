package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartrecipes.shared.data.local.entity.RecipeFtsEntity
import com.smartrecipes.shared.data.local.entity.RecipeFtsMapEntity

/**
 * Maintenance de l'index plein texte (design §7.1). Le dépôt réécrit l'entrée FTS d'une recette à
 * chaque écriture ou merge. Le `rowid` stable est fourni par [RecipeFtsMapEntity].
 */
@Dao
interface RecipeFtsDao {

    @Query("SELECT rowid FROM recipe_fts_map WHERE recipe_id = :recipeId")
    suspend fun rowIdOf(recipeId: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMap(map: RecipeFtsMapEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFts(fts: RecipeFtsEntity)

    @Query("DELETE FROM recipes_fts WHERE rowid = :rowId")
    suspend fun deleteFts(rowId: Long)

    @Query("DELETE FROM recipe_fts_map WHERE recipe_id = :recipeId")
    suspend fun deleteMap(recipeId: String)

    /**
     * Garantit un `rowid` pour [recipeId] : renvoie l'existant ou en crée un. La table FTS est
     * ensuite écrite sur ce `rowid` par [upsertFts].
     */
    suspend fun ensureRowId(recipeId: String): Long {
        rowIdOf(recipeId)?.let { return it }
        val inserted = insertMap(RecipeFtsMapEntity(recipeId = recipeId))
        // Insertion ignorée (course) : relire la valeur garantie présente.
        return if (inserted == -1L) requireNotNull(rowIdOf(recipeId)) else inserted
    }
}
