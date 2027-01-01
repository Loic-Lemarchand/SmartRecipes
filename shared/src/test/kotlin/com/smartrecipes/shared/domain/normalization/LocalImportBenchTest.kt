package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Test des imports gratuits (2026-11-09) : l'analyse locale d'abord, comme sur le téléphone, sur les
 * mêmes recettes que le test automatique de l'IA (supabase/selftest/cases/local-import.json).
 * Écrit build/local-import-bench.json, que supabase/selftest/free-import.js note et complète par
 * l'IA pour les analyses incomplètes. Ici : jamais de texte sans recette accepté, et chaque
 * analyse jugée complète conforme à l'attendu.
 */
class LocalImportBenchTest {

    private val casesFile = File("../supabase/selftest/cases/local-import.json")

    @Test
    fun `analyse locale des cas de test, resultats pour le rapport`() {
        assertTrue(casesFile.exists(), "cas manquants : node supabase/selftest/make-cases.js")
        val cases = Json.parseToJsonElement(casesFile.readText()).jsonArray
        val problems = mutableListOf<String>()
        val results = buildJsonArray {
            for (case in cases) {
                val c = case.jsonObject
                val id = c.getValue("id").jsonPrimitive.content
                val analysis = LocalRecipeTextParser.analyze(c.getValue("text").jsonPrimitive.content)
                // Invariant : un texte sans recette n'est jamais accepté sans l'IA.
                if (c.getValue("notRecipe").jsonPrimitive.boolean) {
                    assertFalse(analysis?.complete == true, "$id : un texte sans recette ne doit pas être accepté")
                }
                val result = result(id, analysis)
                // Une analyse jugée complète est importée telle quelle, sans l'IA : elle doit être juste.
                if (analysis?.complete == true) problems += problems(id, c.getValue("expect").jsonObject, result)
                add(result)
            }
        }
        File("build").mkdirs()
        File("build/local-import-bench.json").writeText(Json.encodeToString(JsonArray.serializer(), results))
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    /** Écarts avec l'attendu du cas (mêmes règles que `parse-recipe/essais/check.ts`). */
    private fun problems(id: String, expect: JsonObject, result: JsonObject): List<String> = buildList {
        val servings = result["servings"]
        expect["servings"]?.let { if (servings != it) add("$id : $servings personnes au lieu de $it") }
        val steps = result.getValue("steps").jsonArray.size
        val (min, max) = expect.getValue("steps").jsonArray.map { it.jsonPrimitive.int }
        if (steps !in min..max) add("$id : $steps étapes au lieu de $min à $max")
        val notes = result["notes"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val stepTexts = result.getValue("steps").jsonArray.map { it.jsonObject.getValue("text").jsonPrimitive.content }
        for (note in expect["notes"]?.jsonArray.orEmpty().map(::regex)) {
            if (!note.containsMatchIn(notes)) add("$id : note absente, ${note.pattern}")
            if (stepTexts.any(note::containsMatchIn)) add("$id : note parmi les étapes, ${note.pattern}")
        }
        val ingredients = result.getValue("ingredients").jsonArray.map { it.jsonObject }
        for (line in expect.getValue("ing").jsonArray.map { it.jsonArray }) {
            val name = regex(line[2])
            val found = ingredients.find { name.containsMatchIn(it.getValue("name").jsonPrimitive.content) }
            if (found == null) {
                add("$id : ingrédient absent, ${name.pattern}")
                continue
            }
            val wanted = line[0].jsonPrimitive.doubleOrNull
            val quantity = found.getValue("quantity").jsonPrimitive.doubleOrNull
            if (wanted != null && (quantity == null || abs(quantity - wanted) > TOLERANCE)) {
                add("$id : ${name.pattern} = $quantity au lieu de $wanted")
            }
            val unit = found.getValue("unit").jsonPrimitive.contentOrNull.orEmpty()
            if (line[1] !is JsonNull && !regex(line[1]).containsMatchIn(unit)) {
                add("$id : ${name.pattern}, unité « $unit »")
            }
        }
    }

    private fun regex(value: JsonElement): Regex =
        Regex(value.jsonObject.getValue("re").jsonPrimitive.content, RegexOption.IGNORE_CASE)

    private fun result(id: String, analysis: LocalRecipeTextParser.Analysis?): JsonObject = buildJsonObject {
        put("id", id)
        put("complete", analysis?.complete == true)
        val r = analysis?.recipe ?: return@buildJsonObject
        put("title", r.title)
        put("notes", r.notes)
        put("servings", r.servings)
        put("prep_time", r.prepTimeMin)
        put("cook_time", r.cookTimeMin)
        put("total_time", r.totalTimeMin)
        put("language", r.language)
        put("tags", buildJsonArray { r.tags.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
        // Ce que l'utilisateur voit : la recette après la normalisation de l'application (quantité, unité).
        val content = RecipeNormalizer.normalize(r, UnitSystem.METRIC)
        put(
            "ingredients",
            buildJsonArray {
                content.ingredients.forEach { i ->
                    add(
                        buildJsonObject {
                            put("quantity", i.quantity)
                            put("unit", i.unit?.let { UNIT_TEXT[it] } ?: i.customUnit)
                            put("name", i.name)
                            put("group", i.group)
                            put("note", i.note)
                        }
                    )
                }
            }
        )
        put("steps", buildJsonArray { content.steps.forEach { add(buildJsonObject { put("text", it.text) }) } })
        put("diet_flags", JsonNull)
    }

    private companion object {
        const val TOLERANCE = 0.011

        /** Unité affichée (français, et l'abréviation anglaise entre parenthèses pour la notation). */
        val UNIT_TEXT = mapOf(
            UnitCode.G to "g", UnitCode.KG to "kg", UnitCode.MG to "mg", UnitCode.OZ to "oz", UnitCode.LB to "lb",
            UnitCode.ML to "ml", UnitCode.CL to "cl", UnitCode.DL to "dl", UnitCode.L to "l",
            UnitCode.TSP to "c. à c. (tsp)", UnitCode.TBSP to "c. à s. (tbsp)", UnitCode.CUP to "cup",
            UnitCode.FL_OZ to "fl oz", UnitCode.CLOVE to "gousse", UnitCode.SLICE to "tranche",
            UnitCode.PACKET to "sachet", UnitCode.BUNCH to "bouquet", UnitCode.CAN to "boîte",
            UnitCode.PINCH to "pincée (pinch)"
        )
    }
}
