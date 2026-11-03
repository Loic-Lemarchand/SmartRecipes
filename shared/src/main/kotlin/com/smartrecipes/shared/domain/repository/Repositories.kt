package com.smartrecipes.shared.domain.repository

import com.smartrecipes.shared.domain.model.CookEvent
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.Profile
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.model.ShoppingListId
import com.smartrecipes.shared.domain.model.UserPreferences
import com.smartrecipes.shared.domain.model.UserRecipeState
import kotlinx.coroutines.flow.Flow

/**
 * Interfaces de dépôts du domaine (design §2.2). Les implémentations (couche data, exposant des
 * Flow Room) sont fournies par les features suivantes ; le domaine ne connaît que ces contrats.
 */

interface RecipeRepository {
    fun observeRecipe(id: RecipeId): Flow<Recipe?>
    fun observeAll(): Flow<List<Recipe>>
    suspend fun save(recipe: Recipe)
    suspend fun softDelete(id: RecipeId)
}

interface CollectionRepository {
    fun observeAll(): Flow<List<RecipeCollection>>
    suspend fun save(collection: RecipeCollection)
    suspend fun addRecipe(collectionId: com.smartrecipes.shared.domain.model.CollectionId, recipeId: RecipeId)
    suspend fun removeRecipe(collectionId: com.smartrecipes.shared.domain.model.CollectionId, recipeId: RecipeId)
    suspend fun softDelete(id: com.smartrecipes.shared.domain.model.CollectionId)
}

interface ShoppingRepository {
    fun observeLists(): Flow<List<ShoppingList>>
    fun observeItems(listId: ShoppingListId): Flow<List<ShoppingItem>>
    suspend fun saveItems(items: List<ShoppingItem>)
    suspend fun setChecked(itemId: com.smartrecipes.shared.domain.model.ShoppingItemId, checked: Boolean)
}

interface UserStateRepository {
    fun observe(recipeId: RecipeId): Flow<UserRecipeState?>
    suspend fun setFavorite(recipeId: RecipeId, favorite: Boolean)
    suspend fun setPersonalRating(recipeId: RecipeId, rating: Int?)
    suspend fun setPersonalNotes(recipeId: RecipeId, notes: String?)
    suspend fun markCooked(recipeId: RecipeId)
    suspend fun observeCookEvents(recipeId: RecipeId): Flow<List<CookEvent>>
    suspend fun setCookingProgress(recipeId: RecipeId, active: Boolean, step: Int?, servings: Int?)
    suspend fun setCheckedIngredients(
        recipeId: RecipeId,
        checkedIngredientIds: List<com.smartrecipes.shared.domain.model.IngredientId>
    )
}

interface ProfileRepository {
    fun observeProfile(): Flow<Profile?>
    suspend fun updateUsername(username: String)
}

interface PreferencesRepository {
    fun observePreferences(): Flow<UserPreferences>
    suspend fun update(preferences: UserPreferences)
}

interface ImportRepository {
    suspend fun parseText(text: String): ImportDraft
    suspend fun parseUrl(url: String): ImportDraft
}

interface AuthRepository {
    val isSignedIn: Flow<Boolean>
    suspend fun signInWithGoogle(idToken: String)
    suspend fun signInWithEmail(email: String, password: String)
    suspend fun signOut()
}

interface DeviceSessionRepository {
    fun observeSessions(): Flow<List<com.smartrecipes.shared.domain.model.DeviceSession>>
    suspend fun revoke(id: com.smartrecipes.shared.domain.model.DeviceSessionId)
}

interface SyncRepository {
    suspend fun syncNow()
    fun observeStatus(): Flow<com.smartrecipes.shared.domain.model.SyncStatus>
}
