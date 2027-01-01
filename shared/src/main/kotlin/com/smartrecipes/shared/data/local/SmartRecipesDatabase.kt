package com.smartrecipes.shared.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartrecipes.shared.data.local.dao.CollectionDao
import com.smartrecipes.shared.data.local.dao.CookEventDao
import com.smartrecipes.shared.data.local.dao.HouseholdDao
import com.smartrecipes.shared.data.local.dao.ImportJobDao
import com.smartrecipes.shared.data.local.dao.MealPlanDao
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
import com.smartrecipes.shared.data.local.entity.HouseholdEntity
import com.smartrecipes.shared.data.local.entity.HouseholdMemberEntity
import com.smartrecipes.shared.data.local.entity.ImportJobEntity
import com.smartrecipes.shared.data.local.entity.IngredientEntity
import com.smartrecipes.shared.data.local.entity.MealPlanEntryEntity
import com.smartrecipes.shared.data.local.entity.MealPlanWeekEntity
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
 * Base locale unique (téléphone et montre), design §7.1. Version 6 ([MIGRATION_1_2], [MIGRATION_2_3],
 * [MIGRATION_3_4], [MIGRATION_4_5], [MIGRATION_5_6]), schéma exporté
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
        HouseholdEntity::class,
        HouseholdMemberEntity::class,
        MealPlanEntryEntity::class,
        MealPlanWeekEntity::class,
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
    abstract fun householdDao(): HouseholdDao
    abstract fun mealPlanDao(): MealPlanDao

    companion object {
        const val VERSION = 6
        const val NAME = "smartrecipes.db"

        /** Version 2 : « Mon frigo » rejoint les préférences synchronisées (`fridge_items`). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN fridge_items TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /** Version 3 : provenance et crédit de la photo d'une recette (`image_credit`, JSON). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recipes ADD COLUMN image_credit TEXT")
            }
        }

        /**
         * Version 4 (S28, partage) : familles et groupes, planning synchronisé, liste de la famille
         * (`shopping_lists.household_id`) et compte auteur d'une écriture en attente.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE shopping_lists ADD COLUMN household_id TEXT")
                db.execSQL("ALTER TABLE pending_writes ADD COLUMN account_id TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `households` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, `created_by` TEXT, `updated_at` INTEGER NOT NULL, " +
                        "`deleted_at` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `household_members` (`id` TEXT NOT NULL, " +
                        "`household_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`role` TEXT NOT NULL, `joined_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`deleted_at` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_household_members_household_id` " +
                        "ON `household_members` (`household_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_household_members_user_id` ON `household_members` (`user_id`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `meal_plan_entries` (`id` TEXT NOT NULL, `owner_id` TEXT NOT NULL, " +
                        "`household_id` TEXT, `day` TEXT NOT NULL, `recipe_id` TEXT NOT NULL, " +
                        "`recipe_title` TEXT NOT NULL, `servings` INTEGER NOT NULL, `position` REAL NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_plan_entries_day` ON `meal_plan_entries` (`day`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `meal_plan_weeks` (`id` TEXT NOT NULL, `owner_id` TEXT NOT NULL, " +
                        "`household_id` TEXT, `monday` TEXT NOT NULL, `list_id` TEXT, `contribution` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }

        /**
         * Version 5 : notes de la recette (`notes`). Le curseur des recettes repart de zéro : des notes
         * écrites ailleurs (site) ont pu être reçues, et laissées de côté, par la version 4 ; sans
         * relecture, la prochaine modification sur ce téléphone les effacerait.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recipes ADD COLUMN notes TEXT")
                db.execSQL("DELETE FROM sync_cursors WHERE table_name = 'recipes'")
            }
        }

        /**
         * Version 6 : recettes épinglées « à faire » (`pinned_at`). Le curseur des états repart de zéro :
         * une épingle posée ailleurs (site) a pu être reçue, et laissée de côté, par la version 5.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_recipe_state ADD COLUMN pinned_at INTEGER")
                db.execSQL("DELETE FROM sync_cursors WHERE table_name = 'user_recipe_state'")
            }
        }
    }
}
