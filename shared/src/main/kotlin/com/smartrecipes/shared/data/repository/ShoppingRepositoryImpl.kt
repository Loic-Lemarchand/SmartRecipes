package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.ShoppingDao
import com.smartrecipes.shared.data.local.entity.ShoppingItemEntity
import com.smartrecipes.shared.data.local.entity.ShoppingListEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.model.ShoppingListId
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Listes de courses (design §11.6). Cochage en PATCH is_checked ; articles complets en UPSERT. */
class ShoppingRepositoryImpl(
    private val dao: ShoppingDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val json: Json = Json { encodeDefaults = true }
) : ShoppingRepository {

    private companion object {
        /** Limite serveur de `shopping_items.note`. */
        const val MAX_NOTE = 200
    }

    override suspend fun createList(name: String): ShoppingList? {
        val ownerId = currentUser.currentUserId() ?: return null
        return localWriter.write {
            val entity = ShoppingListEntity(
                id = UUID.randomUUID().toString(),
                ownerId = ownerId.toString(),
                name = name.trim(),
                createdAt = updatedAt,
                updatedAt = updatedAt,
                deletedAt = null
            )
            dao.upsertList(entity)
            val payload = buildJsonObject {
                put("id", JsonPrimitive(entity.id))
                put("owner_id", JsonPrimitive(entity.ownerId))
                put("name", JsonPrimitive(entity.name))
                put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            }
            enqueue(
                SyncTable.SHOPPING_LISTS,
                entity.id,
                WriteOp.UPSERT,
                json.encodeToString(JsonObject.serializer(), payload)
            )
            ShoppingList(
                id = UUID.fromString(entity.id),
                ownerId = ownerId,
                name = entity.name,
                createdAt = TimeMapping.millisToInstant(updatedAt),
                updatedAt = TimeMapping.millisToInstant(updatedAt)
            )
        }
    }

    override suspend fun deleteList(id: ShoppingListId) {
        localWriter.write {
            dao.softDeleteList(id.toString(), updatedAt)
            val payload = buildJsonObject {
                put("id", JsonPrimitive(id.toString()))
                put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
                put("deleted_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            }
            enqueue(
                SyncTable.SHOPPING_LISTS,
                id.toString(),
                WriteOp.PATCH,
                json.encodeToString(JsonObject.serializer(), payload)
            )
        }
    }

    override suspend fun deleteItems(ids: List<ShoppingItemId>) {
        if (ids.isEmpty()) return
        localWriter.write {
            ids.forEach { id ->
                dao.softDeleteItem(id.toString(), updatedAt)
                val payload = buildJsonObject {
                    put("id", JsonPrimitive(id.toString()))
                    put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
                    put("deleted_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
                }
                enqueue(
                    SyncTable.SHOPPING_ITEMS,
                    id.toString(),
                    WriteOp.PATCH,
                    json.encodeToString(JsonObject.serializer(), payload)
                )
            }
        }
    }

    override fun observeLists(): Flow<List<ShoppingList>> = dao.observeLists().map { list ->
        list.map {
            ShoppingList(
                id = UUID.fromString(it.id),
                ownerId = UUID.fromString(it.ownerId),
                name = it.name,
                createdAt = TimeMapping.millisToInstant(it.createdAt),
                updatedAt = TimeMapping.millisToInstant(it.updatedAt),
                householdId = it.householdId?.let(UUID::fromString)
            )
        }
    }

    override fun observeItems(listId: ShoppingListId): Flow<List<ShoppingItem>> =
        dao.observeItems(listId.toString()).map { list -> list.map { it.toDomain() } }

    override suspend fun saveItems(items: List<ShoppingItem>) {
        if (items.isEmpty()) return
        localWriter.write {
            items.forEach { item ->
                val entity = item.toEntity(updatedAt)
                dao.upsertItem(entity)
                enqueue(SyncTable.SHOPPING_ITEMS, entity.id, WriteOp.UPSERT, itemPayload(item, updatedAt))
            }
        }
    }

    override suspend fun setChecked(itemId: ShoppingItemId, checked: Boolean) {
        localWriter.write {
            dao.setChecked(itemId.toString(), checked, updatedAt)
            val payload = buildJsonObject {
                put("id", JsonPrimitive(itemId.toString()))
                put("is_checked", JsonPrimitive(checked))
                put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            }
            enqueue(
                SyncTable.SHOPPING_ITEMS,
                itemId.toString(),
                WriteOp.PATCH,
                json.encodeToString(JsonObject.serializer(), payload)
            )
        }
    }

    private fun itemPayload(item: ShoppingItem, updatedAt: Long): String {
        val obj = buildJsonObject {
            put("id", JsonPrimitive(item.id.toString()))
            put("list_id", JsonPrimitive(item.listId.toString()))
            put("owner_id", JsonPrimitive(item.ownerId.toString()))
            put("name", JsonPrimitive(item.name))
            put("normalized_key", JsonPrimitive(item.normalizedName))
            item.quantity?.let { put("quantity", JsonPrimitive(it)) }
            item.unit?.let { put("unit", JsonPrimitive(it.name)) }
            put("aisle", JsonPrimitive(item.aisle.name))
            put("is_checked", JsonPrimitive(item.isChecked))
            put("in_pantry", JsonPrimitive(item.inPantry))
            put("is_manual", JsonPrimitive(item.isManual))
            item.note?.let { put("note", JsonPrimitive(it.take(MAX_NOTE))) }
            put("source_recipe_ids", JsonArray(item.sourceRecipeIds.map { JsonPrimitive(it.toString()) }))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun ShoppingItem.toEntity(updatedAt: Long) = ShoppingItemEntity(
        id = id.toString(), listId = listId.toString(), ownerId = ownerId.toString(), name = name,
        normalizedName = normalizedName, quantity = quantity, unit = unit?.name, aisle = aisle.name,
        isChecked = isChecked, isManual = isManual, inPantry = inPantry, note = note,
        sourceRecipeIds = sourceRecipeIds.map { it.toString() },
        createdAt = TimeMapping.instantToMillis(createdAt), updatedAt = updatedAt, deletedAt = null
    )

    private fun ShoppingItemEntity.toDomain() = ShoppingItem(
        id = UUID.fromString(id), listId = UUID.fromString(listId), ownerId = UUID.fromString(ownerId),
        name = name, normalizedName = IngredientNameNormalizer.repair(normalizedName), quantity = quantity,
        unit = unit?.let { runCatching { UnitCode.valueOf(it) }.getOrNull() },
        aisle = runCatching { Aisle.valueOf(aisle) }.getOrDefault(Aisle.OTHER),
        isChecked = isChecked, isManual = isManual, inPantry = inPantry, note = note,
        sourceRecipeIds = sourceRecipeIds.map(UUID::fromString),
        createdAt = TimeMapping.millisToInstant(createdAt), updatedAt = TimeMapping.millisToInstant(updatedAt)
    )
}
