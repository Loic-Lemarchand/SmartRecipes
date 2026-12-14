package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.data.remote.dto.ParseRequestDto
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/**
 * Le corps envoyé à `parse-recipe` doit passer le schéma zod du serveur : champs facultatifs
 * ABSENTS (jamais `null`), valeurs par défaut présentes.
 */
class FunctionsRequestEncodingTest {

    private val json = FunctionsDataSource.FUNCTIONS_JSON

    @Test
    fun `import texte sans url ni image nulles`() {
        val body = json.encodeToJsonElement(
            ParseRequestDto.serializer(),
            ParseRequestDto(kind = "TEXT", text = "Pâtes au pesto : 200 g de pâtes.")
        ).jsonObject

        assertFalse("url" in body, "url: null est refusé par zod (.optional())")
        assertFalse("image" in body)
        assertEquals(JsonPrimitive("fr"), body["locale"])
        assertEquals(JsonPrimitive("METRIC"), body["unit_system"])
    }

    @Test
    fun `import lien sans texte nul`() {
        val body = json.encodeToJsonElement(
            ParseRequestDto.serializer(),
            ParseRequestDto(kind = "URL", url = "https://example.com/recette")
        ).jsonObject

        assertFalse("text" in body)
        assertEquals(JsonPrimitive("https://example.com/recette"), body["url"])
    }
}
