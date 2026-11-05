package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.remote.dto.CollectionDto
import com.smartrecipes.shared.data.remote.dto.IngredientDto
import com.smartrecipes.shared.data.remote.dto.ShoppingItemDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Conversions et classifications pures du branchement Supabase (design §7.3, §7.4). */
class SupabaseSyncMappingTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun obj(raw: String): JsonObject = json.parseToJsonElement(raw).jsonObject

    @Test
    fun `classes d'echec selon le statut HTTP`() {
        assertEquals(PushFailureClass.SESSION, SupabaseRemoteWriter.failureClassOf(401))
        listOf(408, 429, 500, 503).forEach {
            assertEquals(PushFailureClass.TRANSIENT, SupabaseRemoteWriter.failureClassOf(it), "HTTP $it")
        }
        listOf(400, 403, 404, 409).forEach {
            assertEquals(PushFailureClass.DEFINITIVE, SupabaseRemoteWriter.failureClassOf(it), "HTTP $it")
        }
    }

    @Test
    fun `un tombstone porte un deleted_at non nul`() {
        assertTrue(SupabaseRemoteWriter.isTombstone(obj("""{"id":"a","deleted_at":"2026-11-04T10:00:00Z"}""")))
        assertFalse(SupabaseRemoteWriter.isTombstone(obj("""{"id":"a","deleted_at":null}""")))
        assertFalse(SupabaseRemoteWriter.isTombstone(obj("""{"id":"a","title":"T"}""")))
    }

    @Test
    fun `horodatages PostgREST avec decalage et microsecondes`() {
        val row = obj(
            """{"id":"r1","synced_at":"2026-11-04T10:00:00.123456+00:00",
               "updated_at":"2026-11-04T11:00:00+01:00","deleted_at":null}"""
        )
        val parsed = RemoteRowParser.parse(row)
        assertEquals(TimeMapping.isoToMillis("2026-11-04T10:00:00.123Z"), parsed.syncedAtMillis)
        assertEquals(TimeMapping.isoToMillis("2026-11-04T10:00:00Z"), parsed.updatedAtMillis)
        assertFalse(parsed.deleted)
        // Le curseur exact garde les microsecondes, sans « + » à encoder dans l'URL.
        assertEquals("2026-11-04T10:00:00.123456Z", RemoteRowParser.exactSyncedAt(row))
    }

    @Test
    fun `ligne supprimee cote serveur`() {
        val row = obj(
            """{"id":"r1","synced_at":"2026-11-04T10:00:00Z","updated_at":"2026-11-04T10:00:00Z",
               "deleted_at":"2026-11-04T10:00:00Z"}"""
        )
        assertTrue(RemoteRowParser.parse(row).deleted)
    }

    @Test
    fun `article de courses tire depuis PostgREST`() {
        val dto = json.decodeFromString(
            ShoppingItemDto.serializer(),
            """{"id":"i1","list_id":"l1","owner_id":"o1","name":"Farine","normalized_key":"farine",
               "quantity":500.5,"unit":"G","aisle":"GROCERY","is_checked":true,"in_pantry":false,
               "is_manual":false,"source_recipe_ids":["r1","r2"],"note":null,"position":0,
               "created_at":"2026-11-04T10:00:00+00:00","updated_at":"2026-11-04T10:00:01.5+00:00",
               "deleted_at":null,"synced_at":"2026-11-04T10:00:02+00:00"}"""
        )
        val entity = PulledEntities.shoppingItem(dto)
        assertEquals("farine", entity.normalizedName)
        assertEquals(500.5, entity.quantity!!, 1e-9)
        assertTrue(entity.isChecked)
        assertEquals(listOf("r1", "r2"), entity.sourceRecipeIds)
        assertEquals(TimeMapping.isoToMillis("2026-11-04T10:00:01.500Z"), entity.updatedAt)
        assertNull(entity.deletedAt)
    }

    @Test
    fun `collection intelligente et couverture locale conservee`() {
        val dto = json.decodeFromString(
            CollectionDto.serializer(),
            """{"id":"c1","owner_id":"o1","name":"Rapide","emoji":"⚡","color":null,"position":2.5,
               "smart_filter":{"max_minutes":30},"visibility":"PRIVATE",
               "created_at":"2026-11-04T10:00:00Z","updated_at":"2026-11-04T10:00:00Z","deleted_at":null}"""
        )
        val entity = PulledEntities.collection(dto, localCoverRecipeId = "r9")
        assertEquals("""{"max_minutes":30}""", entity.smartFilter)
        assertEquals("r9", entity.coverRecipeId)
        assertEquals(2.5, entity.position, 1e-9)
    }

    @Test
    fun `le nom normalise d'un ingredient part vide plutot que nul`() {
        val dto = IngredientDto(
            id = "i1",
            recipeId = "r1",
            ownerId = "o1",
            position = 0,
            name = "Sel",
            createdAt = "2026-11-04T10:00:00Z",
            updatedAt = "2026-11-04T10:00:00Z"
        )
        val encoded = Json { encodeDefaults = true }.encodeToJsonElement(IngredientDto.serializer(), dto).jsonObject
        assertEquals(JsonPrimitive(""), encoded["normalized_name"])
    }
}
