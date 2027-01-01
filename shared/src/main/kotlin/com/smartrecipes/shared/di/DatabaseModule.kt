package com.smartrecipes.shared.di

import android.content.Context
import androidx.room.Room
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.dao.HouseholdDao
import com.smartrecipes.shared.data.local.dao.MealPlanDao
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.local.dao.RecipeFtsDao
import com.smartrecipes.shared.data.local.dao.UserRecipeStateDao
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.PendingWriteQueue
import com.smartrecipes.shared.domain.time.TrustedClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Fournit la base Room, les DAO et la file d'écritures (design §7.1, §7.2). */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SmartRecipesDatabase =
        Room.databaseBuilder(context, SmartRecipesDatabase::class.java, SmartRecipesDatabase.NAME)
            .addMigrations(
                SmartRecipesDatabase.MIGRATION_1_2,
                SmartRecipesDatabase.MIGRATION_2_3,
                SmartRecipesDatabase.MIGRATION_3_4,
                SmartRecipesDatabase.MIGRATION_4_5,
                SmartRecipesDatabase.MIGRATION_5_6
            )
            .build()

    @Provides
    fun provideRecipeDao(db: SmartRecipesDatabase): RecipeDao = db.recipeDao()

    @Provides
    fun provideRecipeFtsDao(db: SmartRecipesDatabase): RecipeFtsDao = db.recipeFtsDao()

    @Provides
    fun providePendingWriteDao(db: SmartRecipesDatabase): PendingWriteDao = db.pendingWriteDao()

    @Provides
    fun provideUserRecipeStateDao(db: SmartRecipesDatabase): UserRecipeStateDao = db.userRecipeStateDao()

    @Provides
    @Singleton
    fun provideTrustedClock(): TrustedClock = TrustedClock()

    @Provides
    @Singleton
    fun providePendingWriteQueue(dao: PendingWriteDao, currentUser: CurrentUserProvider): PendingWriteQueue =
        PendingWriteQueue(dao, currentAccount = { currentUser.currentUserId()?.toString() })

    @Provides
    fun provideHouseholdDao(db: SmartRecipesDatabase): HouseholdDao = db.householdDao()

    @Provides
    fun provideMealPlanDao(db: SmartRecipesDatabase): MealPlanDao = db.mealPlanDao()

    @Provides
    @Singleton
    fun provideLocalWriter(db: SmartRecipesDatabase, queue: PendingWriteQueue, clock: TrustedClock): LocalWriter =
        LocalWriter(db, queue, clock)
}
