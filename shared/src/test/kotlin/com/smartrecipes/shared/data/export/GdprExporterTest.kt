package com.smartrecipes.shared.data.export

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.UserPreferences
import com.smartrecipes.shared.domain.model.Visibility
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class GdprExporterTest {

    private val exporter = GdprExporter()

    private fun recipe(imagePath: String?) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
        origin = Origin.IMPORTED, forkedFromId = null, sourceUrl = "https://x.y/r", sourceName = "X",
        title = "Tarte", description = "desc", servings = 4, prepTimeMin = null, cookTimeMin = null,
        totalTimeMin = null, difficulty = null, cuisine = null, imagePath = imagePath, thumbPath = null,
        tags = listOf("dessert"), dietFlags = emptySet(), language = "fr", ingredients = emptyList(),
        steps = emptyList(), cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private val prefs = UserPreferences(
        ownerId = UUID.randomUUID(), unitSystem = UnitSystem.METRIC, language = "fr",
        defaultServings = 4, dietFlags = emptySet(), pantryStaples = emptySet(),
        smartCollectionsEnabled = false, clipboardImportEnabled = true, updatedAt = Instant.EPOCH,
    )

    @Test
    fun `l'export reference les images par chemin et URL signee, jamais le binaire`() {
        val export = exporter.buildExport(
            exportedAtIso = "2026-03-01T10:00:00Z",
            recipes = listOf(recipe("u1/recipes/r1/a.webp")),
            collections = emptyList(),
            shoppingLists = emptyList(),
            preferences = prefs,
            signedUrlFor = { path -> "https://signed.example/$path?token=abc" },
        )
        val text = exporter.encode(export)

        assertTrue(text.contains("u1/recipes/r1/a.webp"), "chemin présent")
        assertTrue(text.contains("image_signed_url"), "URL signée présente")
        assertTrue(text.contains("https://signed.example/"), text)
        // Jamais de données binaires encodées.
        assertFalse(text.contains("base64"), "aucun binaire")
    }

    @Test
    fun `imageReferences collecte chemins distincts avec URL signee`() {
        val refs = exporter.imageReferences(
            listOf(recipe("u1/a.webp"), recipe("u1/a.webp"), recipe(null)),
            signedUrlFor = { "url:$it" },
        )
        assertEquals(1, refs.size)
        assertEquals("u1/a.webp", refs.first().path)
        assertEquals("url:u1/a.webp", refs.first().signedUrl)
    }
}
