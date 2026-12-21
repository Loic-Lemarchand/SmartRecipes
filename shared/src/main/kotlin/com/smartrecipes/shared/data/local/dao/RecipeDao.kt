package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.smartrecipes.shared.data.local.entity.IngredientEntity
import com.smartrecipes.shared.data.local.entity.RecipeEntity
import com.smartrecipes.shared.data.local.entity.StepEntity
import kotlinx.coroutines.flow.Flow

/**
 * Accès aux recettes et à leurs enfants (design §7.1, §11.1). Toutes les lectures filtrent
 * `deleted_at IS NULL` (Ex. 5.5). Les jointures internes garantissent qu'un enfant orphelin
 * temporaire n'est jamais affiché.
 */
@Dao
interface RecipeDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(recipe: RecipeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIngredients(ingredients: List<IngredientEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSteps(steps: List<StepEntity>)

    @Query("SELECT * FROM recipes WHERE id = :id AND deleted_at IS NULL")
    suspend fun findById(id: String): RecipeEntity?

    /*
     * Les sous-requêtes sur `ingredients` et `steps` ne filtrent rien : elles font suivre ces
     * tables par Room. Sans elles, des ingrédients ou étapes arrivés après la recette (premier
     * sync, montre) ne rafraîchissaient pas l'écran, qui gardait une recette vide.
     */
    @Query(
        "SELECT * FROM recipes WHERE id = :id AND deleted_at IS NULL " +
            "AND (SELECT COUNT(*) FROM ingredients WHERE recipe_id = :id) >= 0 " +
            "AND (SELECT COUNT(*) FROM steps WHERE recipe_id = :id) >= 0"
    )
    fun observeById(id: String): Flow<RecipeEntity?>

    @Query(
        "SELECT * FROM recipes WHERE deleted_at IS NULL " +
            "AND (SELECT COUNT(*) FROM ingredients) >= 0 AND (SELECT COUNT(*) FROM steps) >= 0 " +
            "ORDER BY updated_at DESC"
    )
    fun observeAll(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipes WHERE deleted_at IS NULL")
    suspend fun observeAllOnce(): List<RecipeEntity>

    @Query(
        "SELECT * FROM ingredients WHERE recipe_id = :recipeId AND deleted_at IS NULL " +
            "ORDER BY position ASC"
    )
    suspend fun ingredientsOf(recipeId: String): List<IngredientEntity>

    @Query(
        "SELECT * FROM steps WHERE recipe_id = :recipeId AND deleted_at IS NULL " +
            "ORDER BY position ASC"
    )
    suspend fun stepsOf(recipeId: String): List<StepEntity>

    /** Ingrédients et étapes de toutes les recettes, pour lire la bibliothèque en trois requêtes. */
    @Query("SELECT * FROM ingredients WHERE deleted_at IS NULL")
    suspend fun allIngredients(): List<IngredientEntity>

    @Query("SELECT * FROM steps WHERE deleted_at IS NULL")
    suspend fun allSteps(): List<StepEntity>

    /** Suppression physique d'une recette et de ses enfants (merge d'un tombstone, §7.1). */
    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: String)

    @Query("DELETE FROM ingredients WHERE id = :id")
    suspend fun deleteIngredient(id: String)

    @Query("DELETE FROM steps WHERE id = :id")
    suspend fun deleteStep(id: String)

    @Query("DELETE FROM ingredients WHERE recipe_id = :recipeId")
    suspend fun deleteIngredientsOf(recipeId: String)

    @Query("DELETE FROM steps WHERE recipe_id = :recipeId")
    suspend fun deleteStepsOf(recipeId: String)

    // --- Recherche plein texte (FTS) ---

    @Query(
        "SELECT r.* FROM recipes r " +
            "JOIN recipe_fts_map m ON m.recipe_id = r.id " +
            "JOIN recipes_fts f ON f.rowid = m.rowid " +
            "WHERE recipes_fts MATCH :query AND r.deleted_at IS NULL " +
            "ORDER BY r.updated_at DESC"
    )
    suspend fun searchFts(query: String): List<RecipeEntity>

    // --- Bibliothèque : requête dynamique (LibraryQueryBuilder, §11.1) ---

    @RawQuery(observedEntities = [RecipeEntity::class])
    fun queryLibrary(query: SupportSQLiteQuery): Flow<List<RecipeEntity>>
}
