package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.config.DeterministicIds
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.CookEventDao
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.local.dao.UserRecipeStateDao
import com.smartrecipes.shared.data.local.entity.CookEventEntity
import com.smartrecipes.shared.data.local.entity.UserRecipeStateEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.CookDevice
import com.smartrecipes.shared.domain.model.CookEvent
import com.smartrecipes.shared.domain.model.IngredientId
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.repository.UserStateRepository
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * État personnel d'une recette (design §11.3, §7.2). Toutes les écritures utilisent
 * ENSURE_THEN_PATCH : la ligne par défaut (id déterministe) est créée localement si absente, puis
 * les colonnes sont appliquées ; la file reçoit l'op correspondante.
 */
class UserStateRepositoryImpl(
    private val stateDao: UserRecipeStateDao,
    private val cookEventDao: CookEventDao,
    private val recipeDao: RecipeDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val idProvider: () -> UUID = { UUID.randomUUID() },
    private val json: Json = Json { encodeDefaults = true }
) : UserStateRepository {

    override fun observe(recipeId: RecipeId): Flow<UserRecipeState?> =
        stateDao.observeByRecipe(recipeId.toString()).map { it?.toDomain() }

    override fun observeAll(): Flow<List<UserRecipeState>> =
        stateDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun setFavorite(recipeId: RecipeId, favorite: Boolean) {
        patchState(
            recipeId
        ) { entity -> entity.copy(isFavorite = favorite) to columns("is_favorite" to JsonPrimitive(favorite)) }
    }

    override suspend fun setPinned(recipeId: RecipeId, pinnedAt: Instant?) {
        patchState(recipeId) { entity ->
            val millis = pinnedAt?.let(TimeMapping::instantToMillis)
            entity.copy(pinnedAt = millis) to
                columns("pinned_at" to (TimeMapping.millisToIsoOrNull(millis)?.let(::JsonPrimitive) ?: nullJson()))
        }
    }

    override suspend fun setPersonalRating(recipeId: RecipeId, rating: Int?) {
        patchState(recipeId) { entity ->
            entity.copy(personalRating = rating) to
                columns("personal_rating" to (rating?.let(::JsonPrimitive) ?: nullJson()))
        }
    }

    override suspend fun setPersonalNotes(recipeId: RecipeId, notes: String?) {
        patchState(recipeId) { entity ->
            entity.copy(personalNotes = notes) to
                columns("personal_notes" to (notes?.let(::JsonPrimitive) ?: nullJson()))
        }
    }

    override suspend fun setCookingProgress(recipeId: RecipeId, active: Boolean, step: Int?, servings: Int?) {
        patchState(recipeId) { entity ->
            entity.copy(cookingActive = active, cookingStep = step, cookingServings = servings) to columns(
                "cooking_active" to JsonPrimitive(active),
                "cooking_step" to (step?.let(::JsonPrimitive) ?: nullJson()),
                "cooking_servings" to (servings?.let(::JsonPrimitive) ?: nullJson())
            )
        }
    }

    override suspend fun setCheckedIngredients(recipeId: RecipeId, checkedIngredientIds: List<IngredientId>) {
        val ids = checkedIngredientIds.map { it.toString() }
        patchState(recipeId) { entity ->
            entity.copy(checkedIngredientIds = ids) to columns(
                "checked_ingredient_ids" to json.parseToJsonElement(json.encodeToString(ids))
            )
        }
    }

    override suspend fun markCooked(recipeId: RecipeId) {
        val ownerId = currentUser.currentUserId() ?: return
        localWriter.write {
            val cookedAt = updatedAt
            // 1) cook_event (UPSERT) : historique.
            val eventId = idProvider().toString()
            cookEventDao.upsert(
                CookEventEntity(
                    id = eventId,
                    ownerId = ownerId.toString(),
                    recipeId = recipeId.toString(),
                    device = CookDevice.PHONE.name,
                    cookedAt = cookedAt,
                    updatedAt = cookedAt,
                    deletedAt = null
                )
            )
            enqueue(
                SyncTable.COOK_EVENTS,
                eventId,
                WriteOp.UPSERT,
                cookEventPayload(eventId, ownerId.toString(), recipeId.toString(), cookedAt)
            )

            // 2) user_recipe_state.last_cooked_at (ENSURE_THEN_PATCH).
            val stateId = ensureState(ownerId, recipeId, cookedAt)
            stateDao.findById(stateId)?.let { stateDao.update(it.copy(lastCookedAt = cookedAt, updatedAt = cookedAt)) }
            enqueue(
                SyncTable.USER_RECIPE_STATE,
                stateId,
                WriteOp.ENSURE_THEN_PATCH,
                ensurePayload(
                    stateId,
                    ownerId.toString(),
                    recipeId.toString(),
                    cookedAt,
                    columns("last_cooked_at" to JsonPrimitive(TimeMapping.millisToIso(cookedAt)))
                )
            )

            // 3) cooked_count optimiste local (le serveur fait foi, trigger).
            recipeDao.findById(recipeId.toString())?.let {
                recipeDao.upsert(it.copy(cookedCount = it.cookedCount + 1))
            }
        }
    }

    override suspend fun observeCookEvents(recipeId: RecipeId): Flow<List<CookEvent>> =
        cookEventDao.observeByRecipe(recipeId.toString()).map { list ->
            list.map {
                CookEvent(
                    id = UUID.fromString(it.id),
                    ownerId = UUID.fromString(it.ownerId),
                    recipeId = UUID.fromString(it.recipeId),
                    device = runCatching { CookDevice.valueOf(it.device) }.getOrDefault(CookDevice.PHONE),
                    cookedAt = TimeMapping.millisToInstant(it.cookedAt)
                )
            }
        }

    /** Applique un ENSURE_THEN_PATCH : crée la ligne par défaut si absente, applique les colonnes, enfile. */
    private suspend fun patchState(
        recipeId: RecipeId,
        transform: (UserRecipeStateEntity) -> Pair<UserRecipeStateEntity, JsonObject>
    ) {
        val ownerId = currentUser.currentUserId() ?: return
        localWriter.write {
            val stateId = ensureState(ownerId, recipeId, updatedAt)
            val current = stateDao.findById(stateId)!!
            val (updated, columns) = transform(current)
            stateDao.update(updated.copy(updatedAt = updatedAt))
            enqueue(
                SyncTable.USER_RECIPE_STATE,
                stateId,
                WriteOp.ENSURE_THEN_PATCH,
                ensurePayload(stateId, ownerId.toString(), recipeId.toString(), updatedAt, columns)
            )
        }
    }

    /** Crée la ligne d'état par défaut (id déterministe) si absente. Renvoie l'id. */
    private suspend fun ensureState(ownerId: UUID, recipeId: RecipeId, updatedAt: Long): String {
        val id = DeterministicIds.userRecipeState(ownerId, recipeId).toString()
        if (stateDao.findById(id) == null) {
            stateDao.insertIfAbsent(
                UserRecipeStateEntity(
                    id = id, ownerId = ownerId.toString(), recipeId = recipeId.toString(),
                    isFavorite = false, personalRating = null, personalNotes = null, lastCookedAt = null,
                    cookingActive = false, cookingStep = null, cookingServings = null,
                    checkedIngredientIds = emptyList(), updatedAt = updatedAt - 1, deletedAt = null
                )
            )
        }
        return id
    }

    private fun columns(vararg pairs: Pair<String, kotlinx.serialization.json.JsonElement>): JsonObject =
        buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } }

    private fun nullJson() = kotlinx.serialization.json.JsonNull

    private fun ensurePayload(
        id: String,
        ownerId: String,
        recipeId: String,
        updatedAt: Long,
        columns: JsonObject
    ): String {
        val obj = buildJsonObject {
            put("id", JsonPrimitive(id))
            put("owner_id", JsonPrimitive(ownerId))
            put("recipe_id", JsonPrimitive(recipeId))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            columns.forEach { (k, v) -> put(k, v) }
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun cookEventPayload(id: String, ownerId: String, recipeId: String, cookedAt: Long): String {
        val obj = buildJsonObject {
            put("id", JsonPrimitive(id))
            put("owner_id", JsonPrimitive(ownerId))
            put("recipe_id", JsonPrimitive(recipeId))
            put("device", JsonPrimitive(CookDevice.PHONE.name))
            put("cooked_at", JsonPrimitive(TimeMapping.millisToIso(cookedAt)))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(cookedAt)))
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun UserRecipeStateEntity.toDomain() = UserRecipeState(
        id = UUID.fromString(id),
        ownerId = UUID.fromString(ownerId),
        recipeId = UUID.fromString(recipeId),
        isFavorite = isFavorite,
        personalRating = personalRating,
        personalNotes = personalNotes,
        lastCookedAt = TimeMapping.millisToInstantOrNull(lastCookedAt),
        cookingActive = cookingActive,
        cookingStep = cookingStep,
        cookingServings = cookingServings,
        checkedIngredientIds = checkedIngredientIds.map(UUID::fromString),
        updatedAt = TimeMapping.millisToInstant(updatedAt),
        pinnedAt = TimeMapping.millisToInstantOrNull(pinnedAt)
    )
}
