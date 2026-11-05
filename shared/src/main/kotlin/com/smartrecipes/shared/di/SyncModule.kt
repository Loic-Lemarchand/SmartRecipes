package com.smartrecipes.shared.di

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.auth.SessionBlobStore
import com.smartrecipes.shared.data.export.GdprExporter
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.local.dao.RecipeFtsDao
import com.smartrecipes.shared.data.local.dao.SyncCursorDao
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.repository.CollectionRepositoryImpl
import com.smartrecipes.shared.data.repository.ImportRepositoryImpl
import com.smartrecipes.shared.data.repository.PreferencesRepositoryImpl
import com.smartrecipes.shared.data.repository.ProfileRepositoryImpl
import com.smartrecipes.shared.data.repository.RecipeRepositoryImpl
import com.smartrecipes.shared.data.repository.ShoppingRepositoryImpl
import com.smartrecipes.shared.data.repository.UserStateRepositoryImpl
import com.smartrecipes.shared.data.sync.LocalDataWiper
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncCursorStore
import com.smartrecipes.shared.data.sync.SyncStatusStore
import com.smartrecipes.shared.domain.repository.CollectionRepository
import com.smartrecipes.shared.domain.repository.ImportRepository
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.ProfileRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.shopping.AisleClassifier
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import com.smartrecipes.shared.domain.usecase.importing.SaveImportedRecipe
import com.smartrecipes.shared.domain.usecase.importing.StartGeneratedRecipe
import com.smartrecipes.shared.domain.usecase.importing.StartImageImport
import com.smartrecipes.shared.domain.usecase.importing.StartTextImport
import com.smartrecipes.shared.domain.usecase.importing.StartUrlImport
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Fournit le moteur de synchronisation et les implémentations de dépôts (design §7). */
@Module
@InstallIn(SingletonComponent::class)
object SyncModule {

    @Provides
    fun provideSyncCursorDao(db: SmartRecipesDatabase): SyncCursorDao = db.syncCursorDao()

    @Provides
    @Singleton
    fun provideSyncCursorStore(dao: SyncCursorDao): SyncCursorStore = SyncCursorStore(dao)

    @Provides
    @Singleton
    fun provideSyncStatusStore(): SyncStatusStore = SyncStatusStore()

    @Provides
    @Singleton
    fun provideLocalDataWiper(
        db: SmartRecipesDatabase,
        cursors: SyncCursorStore,
        sessionStore: SessionBlobStore
    ): LocalDataWiper = LocalDataWiper(db, cursors, sessionStore)

    @Provides
    @Singleton
    fun provideRecipeRepository(
        recipeDao: RecipeDao,
        ftsDao: RecipeFtsDao,
        localWriter: LocalWriter
    ): RecipeRepository = RecipeRepositoryImpl(recipeDao, ftsDao, localWriter)

    @Provides
    @Singleton
    fun provideImportRepository(
        functions: FunctionsDataSource,
        recipeDao: RecipeDao,
        currentUser: CurrentUserProvider
    ): ImportRepository = ImportRepositoryImpl(functions, recipeDao, currentUser)

    @Provides
    fun provideStartTextImport(repo: ImportRepository): StartTextImport = StartTextImport(repo)

    @Provides
    fun provideStartUrlImport(repo: ImportRepository): StartUrlImport = StartUrlImport(repo)

    @Provides
    fun provideStartImageImport(repo: ImportRepository): StartImageImport = StartImageImport(repo)

    @Provides
    fun provideStartGeneratedRecipe(repo: ImportRepository): StartGeneratedRecipe = StartGeneratedRecipe(repo)

    @Provides
    fun provideSaveImportedRecipe(repo: RecipeRepository): SaveImportedRecipe = SaveImportedRecipe(repo)

    @Provides
    fun provideObserveLibrary(repo: RecipeRepository): com.smartrecipes.shared.domain.usecase.library.ObserveLibrary =
        com.smartrecipes.shared.domain.usecase.library.ObserveLibrary(repo)

    @Provides
    fun provideObserveRecipe(repo: RecipeRepository): com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe =
        com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe(repo)

    @Provides
    fun provideCreateManualRecipe(
        repo: RecipeRepository
    ): com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe =
        com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe(repo)

    // --- DAOs FEAT-006 ---
    @Provides fun provideCookEventDao(db: SmartRecipesDatabase) = db.cookEventDao()

    @Provides fun provideCollectionDao(db: SmartRecipesDatabase) = db.collectionDao()

    @Provides fun provideShoppingDao(db: SmartRecipesDatabase) = db.shoppingDao()

    @Provides
    @Singleton
    fun provideUserStateRepository(
        db: SmartRecipesDatabase,
        localWriter: LocalWriter,
        currentUser: CurrentUserProvider
    ): UserStateRepository = UserStateRepositoryImpl(
        stateDao = db.userRecipeStateDao(),
        cookEventDao = db.cookEventDao(),
        recipeDao = db.recipeDao(),
        localWriter = localWriter,
        currentUser = currentUser
    )

    @Provides
    @Singleton
    fun provideCollectionRepository(
        db: SmartRecipesDatabase,
        localWriter: LocalWriter,
        currentUser: CurrentUserProvider
    ): CollectionRepository = CollectionRepositoryImpl(db.collectionDao(), localWriter, currentUser)

    @Provides
    @Singleton
    fun provideShoppingRepository(
        db: SmartRecipesDatabase,
        localWriter: LocalWriter,
        currentUser: CurrentUserProvider
    ): ShoppingRepository = ShoppingRepositoryImpl(db.shoppingDao(), localWriter, currentUser)

    @Provides
    @Singleton
    fun provideAisleClassifier(): AisleClassifier = AisleClassifier.fromResources()

    @Provides
    @Singleton
    fun provideShoppingListMerger(classifier: AisleClassifier): ShoppingListMerger = ShoppingListMerger(classifier)

    @Provides fun providePreferencesDao(db: SmartRecipesDatabase) = db.preferencesDao()

    @Provides fun provideProfileDao(db: SmartRecipesDatabase) = db.profileDao()

    @Provides
    @Singleton
    fun providePreferencesRepository(
        db: SmartRecipesDatabase,
        localWriter: LocalWriter,
        currentUser: CurrentUserProvider
    ): PreferencesRepository = PreferencesRepositoryImpl(db.preferencesDao(), localWriter, currentUser)

    @Provides
    @Singleton
    fun provideProfileRepository(
        db: SmartRecipesDatabase,
        localWriter: LocalWriter,
        currentUser: CurrentUserProvider
    ): ProfileRepository = ProfileRepositoryImpl(db.profileDao(), localWriter, currentUser)

    @Provides
    @Singleton
    fun provideGdprExporter(): GdprExporter = GdprExporter()
}
