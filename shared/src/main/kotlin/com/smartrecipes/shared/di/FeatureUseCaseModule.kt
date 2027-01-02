package com.smartrecipes.shared.di

import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.repository.FunctionsRecipeAi
import com.smartrecipes.shared.data.repository.FunctionsShoppingTidier
import com.smartrecipes.shared.data.repository.FunctionsSuggestionAi
import com.smartrecipes.shared.data.repository.RoomCookingJobRepository
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.repository.CollectionRepository
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.shopping.AisleClassifier
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import com.smartrecipes.shared.domain.shopping.ShoppingListTidier
import com.smartrecipes.shared.domain.suggestion.SuggestionAi
import com.smartrecipes.shared.domain.usecase.collection.AddRecipeToCollection
import com.smartrecipes.shared.domain.usecase.collection.CreateCollection
import com.smartrecipes.shared.domain.usecase.collection.CreateCollectionWithRecipes
import com.smartrecipes.shared.domain.usecase.collection.DeleteCollection
import com.smartrecipes.shared.domain.usecase.collection.ObserveCollectionMemberships
import com.smartrecipes.shared.domain.usecase.collection.ObserveCollections
import com.smartrecipes.shared.domain.usecase.collection.RemoveRecipeFromCollection
import com.smartrecipes.shared.domain.usecase.collection.RenameCollection
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.ObserveRecipeState
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import com.smartrecipes.shared.domain.usecase.recipe.EditRecipe
import com.smartrecipes.shared.domain.usecase.shopping.AddManualShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.AddRecipesToShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.DeleteShoppingItems
import com.smartrecipes.shared.domain.usecase.shopping.EditShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.ObserveShoppingItems
import com.smartrecipes.shared.domain.usecase.shopping.ObserveShoppingLists
import com.smartrecipes.shared.domain.usecase.shopping.SyncPlanShopping
import com.smartrecipes.shared.domain.usecase.shopping.TidyShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.ToggleShoppingItemChecked
import com.smartrecipes.shared.i18n.AppLocale
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Use cases des collections et des listes de courses (design §11.4, §11.6). */
@Module
@InstallIn(SingletonComponent::class)
object FeatureUseCaseModule {

    @Provides fun provideObserveCollections(repo: CollectionRepository) = ObserveCollections(repo)

    @Provides fun provideObserveCollectionMemberships(repo: CollectionRepository) = ObserveCollectionMemberships(repo)

    @Provides fun provideCreateCollection(repo: CollectionRepository) = CreateCollection(repo)

    @Provides fun provideCreateCollectionWithRecipes(repo: CollectionRepository) =
        CreateCollectionWithRecipes(CreateCollection(repo), AddRecipeToCollection(repo))

    @Provides fun provideRenameCollection(repo: CollectionRepository) = RenameCollection(repo)

    @Provides fun provideDeleteCollection(repo: CollectionRepository) = DeleteCollection(repo)

    @Provides fun provideAddRecipeToCollection(repo: CollectionRepository) = AddRecipeToCollection(repo)

    @Provides fun provideRemoveRecipeFromCollection(repo: CollectionRepository) = RemoveRecipeFromCollection(repo)

    @Provides fun provideEditRecipe(repo: RecipeRepository) = EditRecipe(repo)

    @Provides fun provideUpdateCookingProgress(repo: UserStateRepository) = UpdateCookingProgress(repo)

    @Provides fun provideMarkCooked(repo: UserStateRepository) = MarkCooked(repo)

    @Provides fun provideObserveRecipeState(repo: UserStateRepository) = ObserveRecipeState(repo)

    @Provides fun provideEnsureShoppingList(repo: ShoppingRepository) = EnsureShoppingList(repo)

    @Provides fun provideObserveShoppingLists(repo: ShoppingRepository) = ObserveShoppingLists(repo)

    @Provides fun provideObserveShoppingItems(repo: ShoppingRepository) = ObserveShoppingItems(repo)

    @Provides
    fun provideAddRecipesToShoppingList(repo: ShoppingRepository, merger: ShoppingListMerger) =
        AddRecipesToShoppingList(repo, merger)

    @Provides
    fun provideAddManualShoppingItem(repo: ShoppingRepository, classifier: AisleClassifier) =
        AddManualShoppingItem(repo, classifier)

    @Provides
    fun provideSyncPlanShopping(repo: ShoppingRepository, merger: ShoppingListMerger) = SyncPlanShopping(repo, merger)

    @Provides
    fun provideEditShoppingItem(repo: ShoppingRepository, classifier: AisleClassifier) =
        EditShoppingItem(repo, classifier)

    @Provides fun provideToggleShoppingItemChecked(repo: ShoppingRepository) = ToggleShoppingItemChecked(repo)

    @Provides fun provideDeleteShoppingItems(repo: ShoppingRepository) = DeleteShoppingItems(repo)

    @Provides
    @Singleton
    fun provideCookingJobRepository(db: SmartRecipesDatabase): CookingJobRepository =
        RoomCookingJobRepository(db.importJobDao())

    @Provides
    @Singleton
    fun provideRecipeAi(functions: FunctionsDataSource): RecipeAi =
        FunctionsRecipeAi(functions, AppLocale::contentLanguage)

    @Provides
    @Singleton
    fun provideSuggestionAi(functions: FunctionsDataSource): SuggestionAi =
        FunctionsSuggestionAi(functions, AppLocale::contentLanguage)

    @Provides
    @Singleton
    fun provideShoppingListTidier(functions: FunctionsDataSource): ShoppingListTidier =
        FunctionsShoppingTidier(functions, AppLocale::contentLanguage)

    @Provides
    fun provideTidyShoppingList(repo: ShoppingRepository, tidier: ShoppingListTidier) = TidyShoppingList(repo, tidier)
}
