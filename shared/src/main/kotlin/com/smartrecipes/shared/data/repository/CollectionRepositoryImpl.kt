package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.config.DeterministicIds
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.CollectionDao
import com.smartrecipes.shared.data.local.entity.CollectionEntity
import com.smartrecipes.shared.data.local.entity.CollectionRecipeEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.CollectionRepository
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Collections (design §11.4). Ajout d'une recette avec id déterministe (UUID v5) : un ré-ajout est
 * idempotent (même id, UPSERT). Réordonnancement par position fractionnaire (géré par l'appelant).
 */
class CollectionRepositoryImpl(
    private val dao: CollectionDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val json: Json = Json { encodeDefaults = true }
) : CollectionRepository {

    override fun observeAll(): Flow<List<RecipeCollection>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun save(collection: RecipeCollection) {
        localWriter.write {
            val entity = collection.toEntity(updatedAt)
            dao.upsert(entity)
            enqueue(SyncTable.COLLECTIONS, entity.id, WriteOp.UPSERT, collectionPayload(collection, updatedAt))
        }
    }

    override fun observeMemberships(): Flow<Map<CollectionId, List<RecipeId>>> = dao.observeAllLinks().map { links ->
        links.groupBy({ UUID.fromString(it.collectionId) }, { UUID.fromString(it.recipeId) })
    }

    override suspend fun create(name: String, emoji: String?, color: String?): RecipeCollection? {
        val ownerId = currentUser.currentUserId() ?: return null
        return localWriter.write {
            val now = TimeMapping.millisToInstant(updatedAt)
            val collection = RecipeCollection(
                id = UUID.randomUUID(),
                ownerId = ownerId,
                name = name.trim(),
                emoji = emoji,
                color = color,
                coverRecipeId = null,
                position = (dao.maxPosition() ?: 0.0) + 1.0,
                smartFilter = null,
                createdAt = now,
                updatedAt = now
            )
            val entity = collection.toEntity(updatedAt)
            dao.upsert(entity)
            enqueue(SyncTable.COLLECTIONS, entity.id, WriteOp.UPSERT, collectionPayload(collection, updatedAt))
            collection
        }
    }

    override suspend fun addRecipe(collectionId: CollectionId, recipeId: RecipeId) {
        val ownerId = currentUser.currentUserId() ?: return
        val linkId = DeterministicIds.collectionRecipe(collectionId, recipeId).toString()
        localWriter.write {
            dao.upsertLink(
                CollectionRecipeEntity(
                    id = linkId,
                    collectionId = collectionId.toString(),
                    recipeId = recipeId.toString(),
                    ownerId = ownerId.toString(),
                    position = 0.0,
                    updatedAt = updatedAt,
                    deletedAt = null
                )
            )
            enqueue(
                SyncTable.COLLECTION_RECIPES,
                linkId,
                WriteOp.UPSERT,
                linkPayload(
                    linkId,
                    collectionId.toString(),
                    recipeId.toString(),
                    ownerId.toString(),
                    updatedAt,
                    deleted = false
                )
            )
        }
    }

    override suspend fun removeRecipe(collectionId: CollectionId, recipeId: RecipeId) {
        val ownerId = currentUser.currentUserId() ?: return
        val linkId = DeterministicIds.collectionRecipe(collectionId, recipeId).toString()
        localWriter.write {
            dao.deleteLink(linkId)
            enqueue(
                SyncTable.COLLECTION_RECIPES,
                linkId,
                WriteOp.UPSERT,
                linkPayload(
                    linkId,
                    collectionId.toString(),
                    recipeId.toString(),
                    ownerId.toString(),
                    updatedAt,
                    deleted = true
                )
            )
        }
    }

    override suspend fun softDelete(id: CollectionId) {
        localWriter.write {
            dao.delete(id.toString())
            val payload = buildJsonObject {
                put("id", JsonPrimitive(id.toString()))
                put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
                put("deleted_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            }
            enqueue(
                SyncTable.COLLECTIONS,
                id.toString(),
                WriteOp.UPSERT,
                json.encodeToString(JsonObject.serializer(), payload)
            )
        }
    }

    private fun collectionPayload(c: RecipeCollection, updatedAt: Long): String {
        val obj = buildJsonObject {
            put("id", JsonPrimitive(c.id.toString()))
            put("owner_id", JsonPrimitive(c.ownerId.toString()))
            put("name", JsonPrimitive(c.name))
            c.emoji?.let { put("emoji", JsonPrimitive(it)) }
            c.color?.let { put("color", JsonPrimitive(it)) }
            put("position", JsonPrimitive(c.position))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun linkPayload(
        id: String,
        collectionId: String,
        recipeId: String,
        ownerId: String,
        updatedAt: Long,
        deleted: Boolean
    ): String {
        val obj = buildJsonObject {
            put("id", JsonPrimitive(id))
            put("collection_id", JsonPrimitive(collectionId))
            put("recipe_id", JsonPrimitive(recipeId))
            put("owner_id", JsonPrimitive(ownerId))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            if (deleted) put("deleted_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun RecipeCollection.toEntity(updatedAt: Long) = CollectionEntity(
        id = id.toString(), ownerId = ownerId.toString(), name = name, emoji = emoji, color = color,
        coverRecipeId = coverRecipeId?.toString(), position = position, smartFilter = smartFilter,
        createdAt = TimeMapping.instantToMillis(createdAt), updatedAt = updatedAt, deletedAt = null
    )

    private fun CollectionEntity.toDomain() = RecipeCollection(
        id = UUID.fromString(id), ownerId = UUID.fromString(ownerId), name = name, emoji = emoji,
        color = color, coverRecipeId = coverRecipeId?.let(UUID::fromString), position = position,
        smartFilter = smartFilter, createdAt = TimeMapping.millisToInstant(createdAt),
        updatedAt = TimeMapping.millisToInstant(updatedAt)
    )
}
