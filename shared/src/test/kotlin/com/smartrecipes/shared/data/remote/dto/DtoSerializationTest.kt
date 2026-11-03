package com.smartrecipes.shared.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Vérifie la sérialisation des DTO : colonnes snake_case explicites, group_name (design §4.1). */
class DtoSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `RecipeDto utilise des noms de colonnes snake_case`() {
        val dto = RecipeDto(
            id = "r1",
            ownerId = "u1",
            visibility = "PRIVATE",
            origin = "CREATED",
            title = "Tarte",
            createdAt = "2026-03-01T10:00:00Z",
            updatedAt = "2026-03-01T10:00:00Z"
        )
        val encoded = json.encodeToString(RecipeDto.serializer(), dto)

        assertTrue(encoded.contains("\"owner_id\""), encoded)
        assertTrue(encoded.contains("\"prep_time\""), encoded)
        assertTrue(encoded.contains("\"diet_flags\""), encoded)
        // search_document n'est jamais un champ du DTO.
        assertFalse(encoded.contains("search_document"), encoded)
    }

    @Test
    fun `RecipeDto round-trip`() {
        val dto = RecipeDto(
            id = "r1", ownerId = "u1", visibility = "PRIVATE", origin = "IMPORTED",
            title = "Crème brûlée", tags = listOf("dessert"), dietFlags = listOf("VEGETARIAN"),
            createdAt = "2026-03-01T10:00:00Z", updatedAt = "2026-03-01T11:00:00Z",
            syncedAt = "2026-03-01T11:00:01Z"
        )
        val back = json.decodeFromString(RecipeDto.serializer(), json.encodeToString(RecipeDto.serializer(), dto))
        assertEquals(dto, back)
    }

    @Test
    fun `IngredientDto mappe la colonne group_name`() {
        val dto = IngredientDto(
            id = "i1",
            recipeId = "r1",
            ownerId = "u1",
            position = 0,
            groupName = "Pâte",
            name = "Farine",
            createdAt = "t",
            updatedAt = "t"
        )
        val encoded = json.encodeToString(IngredientDto.serializer(), dto)
        assertTrue(encoded.contains("\"group_name\""), encoded)
        assertFalse(encoded.contains("\"group\""), encoded)

        val back = json.decodeFromString(IngredientDto.serializer(), encoded)
        assertEquals("Pâte", back.groupName)
    }

    @Test
    fun `decodage tolere les colonnes serveur inconnues`() {
        // Le serveur peut renvoyer synced_at ; une colonne inconnue est ignorée (ignoreUnknownKeys).
        val raw = """{"id":"r1","owner_id":"u1","visibility":"PRIVATE","origin":"CREATED",
            "title":"X","created_at":"t","updated_at":"t","search_document":"'x':1","extra":42}"""
        val dto = json.decodeFromString(RecipeDto.serializer(), raw)
        assertEquals("r1", dto.id)
    }
}
