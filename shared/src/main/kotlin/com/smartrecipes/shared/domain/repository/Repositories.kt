package com.smartrecipes.shared.domain.repository

import com.smartrecipes.shared.domain.model.CookEvent
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportReading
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

    /** Recettes de chaque collection (associations actives), par collection. */
    fun observeMemberships(): Flow<Map<com.smartrecipes.shared.domain.model.CollectionId, List<RecipeId>>>

    /** Crée une collection en fin de liste ; null si aucun utilisateur n'est connecté. */
    suspend fun create(name: String, emoji: String?, color: String?): RecipeCollection?
}

interface ShoppingRepository {
    fun observeLists(): Flow<List<ShoppingList>>
    fun observeItems(listId: ShoppingListId): Flow<List<ShoppingItem>>
    suspend fun saveItems(items: List<ShoppingItem>)
    suspend fun setChecked(itemId: com.smartrecipes.shared.domain.model.ShoppingItemId, checked: Boolean)

    /** Crée une liste ; null si aucun utilisateur n'est connecté. */
    suspend fun createList(name: String): ShoppingList?

    /** Supprime des articles (soft delete, PATCH `deleted_at`). */
    suspend fun deleteItems(ids: List<com.smartrecipes.shared.domain.model.ShoppingItemId>)

    /** Supprime une liste (soft delete, PATCH `deleted_at`) ; vider ses articles avant. */
    suspend fun deleteList(id: ShoppingListId)
}

interface UserStateRepository {
    fun observe(recipeId: RecipeId): Flow<UserRecipeState?>

    /** États de toutes les recettes (favoris, réalisées). */
    fun observeAll(): Flow<List<UserRecipeState>>
    suspend fun setFavorite(recipeId: RecipeId, favorite: Boolean)

    /** Épingle la recette « à faire » depuis [pinnedAt], ou la désépingle (null). */
    suspend fun setPinned(recipeId: RecipeId, pinnedAt: java.time.Instant?)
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

    /**
     * Remplace « Mon frigo » par `transform(liste actuelle)`, lu et écrit dans la même transaction
     * (deux ajouts rapprochés ne s'écrasent pas). Renvoie la nouvelle liste, ou null sans utilisateur.
     */
    suspend fun updateFridge(transform: (List<String>) -> List<String>): List<String>?

    /** Déconnexion : efface la copie locale ; la connexion suivante la relit depuis le compte. */
    suspend fun clearLocalCopy()
}

/** Recettes en cuisson (imports analysés en arrière-plan), local à l'appareil. */
interface CookingJobRepository {
    fun observeAll(): Flow<List<com.smartrecipes.shared.domain.model.CookingJob>>
    fun observe(id: java.util.UUID): Flow<com.smartrecipes.shared.domain.model.CookingJob?>
    suspend fun get(id: java.util.UUID): com.smartrecipes.shared.domain.model.CookingJob?
    suspend fun create(
        source: com.smartrecipes.shared.domain.model.CookingSource,
        input: String,
        only: String? = null
    ): com.smartrecipes.shared.domain.model.CookingJob

    /**
     * Plusieurs recettes trouvées : l'utilisateur doit choisir. [sourceText] : texte lu sur les
     * photos, auquel se rapportent les choix ; il remplace alors l'entrée.
     */
    suspend fun markChoice(
        id: java.util.UUID,
        choices: List<com.smartrecipes.shared.domain.model.RecipeChoice>,
        sourceText: String? = null
    )

    /**
     * Recette enregistrée. [sourceText] : texte analysé sur l'appareil (analyse locale), gardé dans
     * la tâche pour « Améliorer avec l'IA » ; il remplace alors l'entrée (photos comprises).
     */
    suspend fun markReady(id: java.util.UUID, recipeId: RecipeId, analyzedLocally: Boolean, sourceText: String? = null)

    /** Tâche dont la recette [recipeId] vient d'une analyse locale (texte gardé), sinon null. */
    fun observeLocalAnalysis(recipeId: RecipeId): Flow<com.smartrecipes.shared.domain.model.CookingJob?>

    /** La recette [recipeId] a été relue par l'IA : plus d'analyse locale à améliorer. */
    suspend fun clearLocalAnalysis(recipeId: RecipeId)
    suspend fun markFailed(id: java.util.UUID, code: String)
    suspend fun markSeen(id: java.util.UUID)
    suspend fun restart(id: java.util.UUID)
    suspend fun delete(id: java.util.UUID)
}

interface ImportRepository {
    /**
     * Texte collé : analyse par l'IA, analyse locale en repli si l'IA échoue. Ici et ci-dessous,
     * [only] : titre de la seule recette à garder (choisie parmi plusieurs) ; null : la source est
     * lue en entier et peut donner plusieurs recettes à proposer.
     */
    suspend fun parseText(text: String, only: String? = null): ImportReading

    /**
     * Premier essai des imports gratuits (2026-11-09) : analyse sur l'appareil seulement, sans IA
     * ni quota ; null si le résultat n'est pas assez complet (l'IA prend alors le relais).
     */
    suspend fun parseTextLocally(text: String, only: String? = null): ImportReading?

    /** « Améliorer avec l'IA » : analyse par l'IA seulement, sans repli local (l'erreur remonte). */
    suspend fun parseTextWithAi(text: String): ImportDraft
    suspend fun parseUrl(url: String, only: String? = null): ImportReading

    /** Photos ou captures d'écran (JPEG), dans l'ordre : lues par l'IA (design §10.1). */
    suspend fun parseImages(jpegs: List<ByteArray>, only: String? = null): ImportReading

    /** Recette inventée par l'IA avec les ingrédients disponibles (« Mon frigo »), mode IA avancée. */
    suspend fun generateFromIngredients(ingredients: List<String>, servings: Int): ImportDraft
}

interface AuthRepository {
    val isSignedIn: Flow<Boolean>

    /** Invité (session anonyme) ; faux pour un compte. Application utilisable sans compte (2026-11-07). */
    val isGuest: Flow<Boolean>

    /** Sans session, crée un invité (hors ligne : réessayé au prochain appel). */
    suspend fun ensureSession()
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
