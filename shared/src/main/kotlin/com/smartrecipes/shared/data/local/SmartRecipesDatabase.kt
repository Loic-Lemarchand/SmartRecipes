package com.smartrecipes.shared.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.smartrecipes.shared.data.local.dao.CollectionDao
import com.smartrecipes.shared.data.local.dao.CookEventDao
import com.smartrecipes.shared.data.local.dao.ImportJobDao
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.dao.PreferencesDao
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.local.dao.RecipeFtsDao
import com.smartrecipes.shared.data.local.dao.ShoppingDao
import com.smartrecipes.shared.data.local.dao.SyncCursorDao
import com.smartrecipes.shared.data.local.dao.UserRecipeStateDao
import com.smartrecipes.shared.data.local.entity.CollectionEntity
import com.smartrecipes.shared.data.local.entity.CollectionRecipeEntity
import com.smartrecipes.shared.data.local.entity.CookEventEntity
import com.smartrecipes.shared.data.local.entity.DeviceSessionEntity
import com.smartrecipes.shared.data.local.entity.ImportJobEntity
import com.smartrecipes.shared.data.local.entity.IngredientEntity
import com.smartrecipes.shared.data.local.entity.PendingUploadEntity
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.local.entity.ProfileEntity
import com.smartrecipes.shared.data.local.entity.RecipeEntity
import com.smartrecipes.shared.data.local.entity.RecipeFtsEntity
import com.smartrecipes.shared.data.local.entity.RecipeFtsMapEntity
import com.smartrecipes.shared.data.local.entity.ShoppingItemEntity
import com.smartrecipes.shared.data.local.entity.ShoppingListEntity
import com.smartrecipes.shared.data.local.entity.StepEntity
import com.smartrecipes.shared.data.local.entity.SyncCursorEntity
import com.smartrecipes.shared.data.local.entity.TimerEntity
import com.smartrecipes.shared.data.local.entity.UserPreferencesEntity
import com.smartrecipes.shared.data.local.entity.UserRecipeStateEntity

/**
 * Base locale unique (téléphone et montre), design §7.1. Version 1, schéma exporté
 * (`exportSchema = true`) vers `shared/schemas/`. Aucune entité synchronisée ne déclare de
 * `@ForeignKey`.
 */
@Database(
    version = SmartRecipesDatabase.VERSION,
    exportSchema = true,
    entities = [
        // Entités synchronisées
        RecipeEntity::class,
        IngredientEntity::class,
        StepEntity::class,
        CollectionEntity::class,
        CollectionRecipeEntity::class,
        ShoppingListEntity::class,
        ShoppingItemEntity::class,
        UserRecipeStateEntity::class,
        CookEventEntity::class,
        ProfileEntity::class,
        UserPreferencesEntity::class,
        DeviceSessionEntity::class,
        // Index plein texte
        RecipeFtsEntity::class,
        RecipeFtsMapEntity::class,
        // Entités locales (non synchronisées)
        PendingWriteEntity::class,
        PendingUploadEntity::class,
        SyncCursorEntity::class,
        ImportJobEntity::class,
        TimerEntity::class
    ]
)
@TypeConverters(Converters::class)
abstract class SmartRecipesDatabase : RoomDatabase() {

    abstract fun recipeDao(): RecipeDao
    abstract fun recipeFtsDao(): RecipeFtsDao
    abstract fun pendingWriteDao(): PendingWriteDao
    abstract fun userRecipeStateDao(): UserRecipeStateDao
    abstract fun syncCursorDao(): SyncCursorDao
    abstract fun cookEventDao(): CookEventDao
    abstract fun collectionDao(): CollectionDao
    abstract fun shoppingDao(): ShoppingDao
    abstract fun preferencesDao(): PreferencesDao
    abstract fun profileDao(): ProfileDao
    abstract fun importJobDao(): ImportJobDao

    companion object {
        const val VERSION = 1
        const val NAME = "smartrecipes.db"
    }
}
