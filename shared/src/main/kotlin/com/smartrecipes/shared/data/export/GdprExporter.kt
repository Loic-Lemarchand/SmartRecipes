package com.smartrecipes.shared.data.export

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.model.UserPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Export RGPD (design §13.2, EX-63). Construit un modèle JSON de toutes les données de
 * l'utilisateur. Les images sont référencées par leur CHEMIN Storage et une URL signée (jamais le
 * binaire). Pur et testable ; le téléchargement/écriture du fichier est fait par l'appelant.
 */
class GdprExporter(
    private val json: Json = Json {
        prettyPrint = true
        encodeDefaults = true
    }
) {

    /** Référence d'image exportée : chemin Storage + URL signée (validité ~7 j). */
    data class ImageRef(val path: String, val signedUrl: String)

    /**
     * @param signedUrlFor résout une URL signée pour un chemin Storage (injecté, pour testabilité).
     */
    fun buildExport(
        exportedAtIso: String,
        recipes: List<Recipe>,
        collections: List<RecipeCollection>,
        shoppingLists: List<ShoppingList>,
        preferences: UserPreferences,
        signedUrlFor: (path: String) -> String,
        shoppingItems: List<ShoppingItem> = emptyList()
    ): JsonObject = buildJsonObject {
        put("schema", JsonPrimitive(1))
        put("exported_at", JsonPrimitive(exportedAtIso))
        put("recipes", recipesJson(recipes, signedUrlFor))
        put("collections", collectionsJson(collections))
        put("shopping_lists", shoppingListsJson(shoppingLists, shoppingItems))
        put("preferences", preferencesJson(preferences))
    }

    fun encode(export: JsonObject): String = json.encodeToString(JsonObject.serializer(), export)

    /** Collecte les images référencées (pour copie/URL signée), jamais le binaire. */
    fun imageReferences(recipes: List<Recipe>, signedUrlFor: (String) -> String): List<ImageRef> =
        recipes.flatMap { listOfNotNull(it.imagePath, it.thumbPath) }
            .distinct()
            .map { ImageRef(path = it, signedUrl = signedUrlFor(it)) }

    private fun recipesJson(recipes: List<Recipe>, signedUrlFor: (String) -> String): JsonArray = buildJsonArray {
        recipes.forEach { r ->
            add(
                buildJsonObject {
                    put("id", JsonPrimitive(r.id.toString()))
                    put("title", JsonPrimitive(r.title))
                    put("origin", JsonPrimitive(r.origin.name))
                    r.description?.let { put("description", JsonPrimitive(it)) }
                    r.notes?.let { put("notes", JsonPrimitive(it)) }
                    r.sourceUrl?.let { put("source_url", JsonPrimitive(it)) }
                    // Image par CHEMIN + URL signée, jamais le binaire.
                    r.imagePath?.let {
                        put("image_path", JsonPrimitive(it))
                        put("image_signed_url", JsonPrimitive(signedUrlFor(it)))
                    }
                    put("ingredients", buildJsonArray { r.ingredients.forEach { i -> add(JsonPrimitive(i.name)) } })
                    put("steps", buildJsonArray { r.steps.forEach { s -> add(JsonPrimitive(s.text)) } })
                    put("tags", buildJsonArray { r.tags.forEach { t -> add(JsonPrimitive(t)) } })
                }
            )
        }
    }

    private fun collectionsJson(collections: List<RecipeCollection>): JsonArray = buildJsonArray {
        collections.forEach { c ->
            add(
                buildJsonObject {
                    put("id", JsonPrimitive(c.id.toString()))
                    put("name", JsonPrimitive(c.name))
                }
            )
        }
    }

    private fun shoppingListsJson(lists: List<ShoppingList>, items: List<ShoppingItem>): JsonArray = buildJsonArray {
        lists.forEach { l ->
            add(
                buildJsonObject {
                    put("id", JsonPrimitive(l.id.toString()))
                    put("name", JsonPrimitive(l.name))
                    put("items", itemsJson(items.filter { it.listId == l.id }))
                }
            )
        }
    }

    private fun itemsJson(items: List<ShoppingItem>): JsonArray = buildJsonArray {
        items.forEach { i ->
            add(
                buildJsonObject {
                    put("name", JsonPrimitive(i.name))
                    i.quantity?.let { put("quantity", JsonPrimitive(it)) }
                    i.unit?.let { put("unit", JsonPrimitive(it.name)) }
                    put("checked", JsonPrimitive(i.isChecked))
                    i.note?.let { put("note", JsonPrimitive(it)) }
                }
            )
        }
    }

    private fun preferencesJson(p: UserPreferences): JsonObject = buildJsonObject {
        put("unit_system", JsonPrimitive(p.unitSystem.name))
        p.language?.let { put("language", JsonPrimitive(it)) }
        put("default_servings", JsonPrimitive(p.defaultServings))
        put("diet_flags", buildJsonArray { p.dietFlags.forEach { add(JsonPrimitive(it.name)) } })
        put("fridge_items", buildJsonArray { p.fridgeItems.forEach { add(JsonPrimitive(it)) } })
    }
}
