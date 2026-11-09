package com.smartrecipes.shared.data.sync

import androidx.room.withTransaction
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.entity.CollectionEntity
import com.smartrecipes.shared.data.local.entity.CollectionRecipeEntity
import com.smartrecipes.shared.data.local.entity.CookEventEntity
import com.smartrecipes.shared.data.local.entity.ProfileEntity
import com.smartrecipes.shared.data.local.entity.RecipeFtsEntity
import com.smartrecipes.shared.data.local.entity.ShoppingItemEntity
import com.smartrecipes.shared.data.local.entity.ShoppingListEntity
import com.smartrecipes.shared.data.local.entity.UserPreferencesEntity
import com.smartrecipes.shared.data.local.entity.UserRecipeStateEntity
import com.smartrecipes.shared.data.mapping.RecipeMappers
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.remote.dto.CollectionDto
import com.smartrecipes.shared.data.remote.dto.CollectionRecipeDto
import com.smartrecipes.shared.data.remote.dto.CookEventDto
import com.smartrecipes.shared.data.remote.dto.IngredientDto
import com.smartrecipes.shared.data.remote.dto.ProfileDto
import com.smartrecipes.shared.data.remote.dto.RecipeDto
import com.smartrecipes.shared.data.remote.dto.ShoppingItemDto
import com.smartrecipes.shared.data.remote.dto.ShoppingListDto
import com.smartrecipes.shared.data.remote.dto.StepDto
import com.smartrecipes.shared.data.remote.dto.UserPreferencesDto
import com.smartrecipes.shared.data.remote.dto.UserRecipeStateDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Application locale des lignes tirées (design §7.4, règle 3 du [Merger]) : upsert Room (et index
 * FTS pour une recette) ou suppression physique, puis abandon de l'écriture en attente perdante.
 * Chaque ligne est appliquée dans sa propre transaction Room.
 */
class RoomMergeApplier(
    private val db: SmartRecipesDatabase,
    private val cache: PulledRowCache,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : MergeApplier {

    override suspend fun pendingUpdatedAt(table: String, id: String): Long? =
        db.pendingWriteDao().find(table, id)?.updatedAt

    override suspend fun applyUpsert(table: String, id: String) {
        val row = cache.take(table, id) ?: return
        db.withTransaction {
            upsertRow(table, row)
            db.pendingWriteDao().deleteByRow(table, id)
        }
    }

    override suspend fun applyDelete(table: String, id: String) {
        cache.take(table, id)
        db.withTransaction {
            deleteRow(table, id)
            db.pendingWriteDao().deleteByRow(table, id)
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun upsertRow(table: String, row: JsonObject) {
        when (table) {
            SyncTable.RECIPES -> {
                val entity = RecipeMappers.dtoToEntity(decode(RecipeDto.serializer(), row))
                db.recipeDao().upsert(entity)
                refreshFts(entity.id)
            }
            SyncTable.INGREDIENTS -> {
                val entity = RecipeMappers.dtoToEntity(decode(IngredientDto.serializer(), row))
                db.recipeDao().upsertIngredients(listOf(entity))
                refreshFts(entity.recipeId)
            }
            SyncTable.STEPS -> db.recipeDao().upsertSteps(
                listOf(RecipeMappers.dtoToEntity(decode(StepDto.serializer(), row)))
            )
            SyncTable.COLLECTIONS -> {
                val dto = decode(CollectionDto.serializer(), row)
                val local = db.collectionDao().findById(dto.id)
                db.collectionDao().upsert(PulledEntities.collection(dto, local?.coverRecipeId))
            }
            SyncTable.COLLECTION_RECIPES ->
                db.collectionDao().upsertLink(
                    PulledEntities.collectionRecipe(decode(CollectionRecipeDto.serializer(), row))
                )
            SyncTable.SHOPPING_LISTS ->
                db.shoppingDao().upsertList(PulledEntities.shoppingList(decode(ShoppingListDto.serializer(), row)))
            SyncTable.SHOPPING_ITEMS ->
                db.shoppingDao().upsertItem(PulledEntities.shoppingItem(decode(ShoppingItemDto.serializer(), row)))
            SyncTable.USER_RECIPE_STATE ->
                db.userRecipeStateDao().upsert(PulledEntities.userState(decode(UserRecipeStateDto.serializer(), row)))
            SyncTable.COOK_EVENTS ->
                db.cookEventDao().upsert(PulledEntities.cookEvent(decode(CookEventDto.serializer(), row)))
            SyncTable.PROFILES ->
                db.profileDao().upsert(PulledEntities.profile(decode(ProfileDto.serializer(), row)))
            SyncTable.USER_PREFERENCES -> {
                val dto = decode(UserPreferencesDto.serializer(), row)
                val clipboard = db.preferencesDao().find(dto.ownerId)?.clipboardImportEnabled ?: true
                db.preferencesDao().upsert(PulledEntities.preferences(dto, clipboard))
            }
            else -> Unit
        }
    }

    private suspend fun deleteRow(table: String, id: String) {
        when (table) {
            SyncTable.RECIPES -> {
                db.recipeDao().deleteIngredientsOf(id)
                db.recipeDao().deleteStepsOf(id)
                db.recipeFtsDao().rowIdOf(id)?.let { db.recipeFtsDao().deleteFts(it) }
                db.recipeFtsDao().deleteMap(id)
                db.recipeDao().deleteRecipe(id)
            }
            SyncTable.INGREDIENTS -> db.recipeDao().deleteIngredient(id)
            SyncTable.STEPS -> db.recipeDao().deleteStep(id)
            SyncTable.COLLECTIONS -> db.collectionDao().delete(id)
            SyncTable.COLLECTION_RECIPES -> db.collectionDao().deleteLink(id)
            SyncTable.SHOPPING_LISTS -> db.shoppingDao().deleteList(id)
            SyncTable.SHOPPING_ITEMS -> db.shoppingDao().deleteItem(id)
            SyncTable.USER_RECIPE_STATE -> db.userRecipeStateDao().deleteById(id)
            SyncTable.COOK_EVENTS -> db.cookEventDao().deleteById(id)
            else -> Unit // profils et préférences : jamais supprimés par le client
        }
    }

    /** Réécrit l'entrée FTS d'une recette depuis Room (titre, ingrédients, tags). */
    private suspend fun refreshFts(recipeId: String) {
        val recipe = db.recipeDao().findById(recipeId) ?: return
        val rowId = db.recipeFtsDao().ensureRowId(recipeId)
        db.recipeFtsDao().upsertFts(
            RecipeFtsEntity(
                rowId = rowId,
                title = recipe.title,
                ingredients = db.recipeDao().ingredientsOf(recipeId).joinToString(" ") { it.name },
                tags = recipe.tags.joinToString(" ")
            )
        )
    }

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, row: JsonObject): T =
        json.decodeFromJsonElement(serializer, row)
}

/** Conversions pures DTO Supabase → entités Room pour le pull (testées sans Room). */
object PulledEntities {

    fun collection(dto: CollectionDto, localCoverRecipeId: String?) = CollectionEntity(
        id = dto.id,
        ownerId = dto.ownerId,
        name = dto.name,
        emoji = dto.emoji,
        color = dto.color,
        coverRecipeId = localCoverRecipeId,
        position = dto.position,
        smartFilter = dto.smartFilter?.takeIf { it !is JsonNull }?.toString(),
        createdAt = TimeMapping.isoToMillis(dto.createdAt),
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun collectionRecipe(dto: CollectionRecipeDto) = CollectionRecipeEntity(
        id = dto.id,
        collectionId = dto.collectionId,
        recipeId = dto.recipeId,
        ownerId = dto.ownerId,
        position = dto.position,
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun shoppingList(dto: ShoppingListDto) = ShoppingListEntity(
        id = dto.id,
        ownerId = dto.ownerId,
        name = dto.name,
        createdAt = TimeMapping.isoToMillis(dto.createdAt),
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun shoppingItem(dto: ShoppingItemDto) = ShoppingItemEntity(
        id = dto.id,
        listId = dto.listId,
        ownerId = dto.ownerId,
        name = dto.name,
        normalizedName = dto.normalizedKey,
        quantity = dto.quantity,
        unit = dto.unit,
        aisle = dto.aisle,
        isChecked = dto.isChecked,
        isManual = dto.isManual,
        inPantry = dto.inPantry,
        note = dto.note,
        sourceRecipeIds = dto.sourceRecipeIds,
        createdAt = TimeMapping.isoToMillis(dto.createdAt),
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun userState(dto: UserRecipeStateDto) = UserRecipeStateEntity(
        id = dto.id,
        ownerId = dto.ownerId,
        recipeId = dto.recipeId,
        isFavorite = dto.isFavorite,
        personalRating = dto.personalRating,
        personalNotes = dto.personalNotes,
        lastCookedAt = TimeMapping.isoToMillisOrNull(dto.lastCookedAt),
        cookingActive = dto.cookingActive,
        cookingStep = dto.cookingStep,
        cookingServings = dto.cookingServings,
        checkedIngredientIds = dto.checkedIngredientIds,
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun cookEvent(dto: CookEventDto) = CookEventEntity(
        id = dto.id,
        ownerId = dto.ownerId,
        recipeId = dto.recipeId,
        device = dto.device,
        cookedAt = TimeMapping.isoToMillis(dto.cookedAt),
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun profile(dto: ProfileDto) = ProfileEntity(
        id = dto.id,
        username = dto.pseudo.orEmpty(),
        avatarUrl = dto.avatarUrl,
        bio = dto.bio,
        createdAt = TimeMapping.isoToMillis(dto.createdAt),
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun preferences(dto: UserPreferencesDto, clipboardImportEnabled: Boolean) = UserPreferencesEntity(
        ownerId = dto.ownerId,
        unitSystem = dto.unitSystem,
        language = dto.language,
        defaultServings = dto.defaultServings,
        dietFlags = dto.dietFlags,
        pantryStaples = dto.pantryStaples,
        smartCollectionsEnabled = dto.smartCollectionsEnabled,
        clipboardImportEnabled = clipboardImportEnabled,
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt),
        fridgeItems = dto.fridgeItems
    )
}
