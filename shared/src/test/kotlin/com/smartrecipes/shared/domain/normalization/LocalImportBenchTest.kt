package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/**
 * Test des imports gratuits (2026-11-09) : l'analyse locale d'abord, comme sur le téléphone, sur les
 * mêmes recettes que le test automatique de l'IA (supabase/selftest/cases/local-import.json).
 * Écrit build/local-import-bench.json, que supabase/selftest/free-import.js note et complète par
 * l'IA pour les analyses incomplètes. Ici, seuls les invariants sont vérifiés.
 */
class LocalImportBenchTest {

    private val casesFile = File("../supabase/selftest/cases/local-import.json")

    @Test
    fun `analyse locale des cas de test, resultats pour le rapport`() {
        assertTrue(casesFile.exists(), "cas manquants : node supabase/selftest/make-cases.js")
        val cases = Json.parseToJsonElement(casesFile.readText()).jsonArray
        val results = buildJsonArray {
            for (case in cases) {
                val c = case.jsonObject
                val id = c.getValue("id").jsonPrimitive.content
                val analysis = LocalRecipeTextParser.analyze(c.getValue("text").jsonPrimitive.content)
                // Invariant : un texte sans recette n'est jamais accepté sans l'IA.
                if (c.getValue("notRecipe").jsonPrimitive.boolean) {
                    assertFalse(analysis?.complete == true, "$id : un texte sans recette ne doit pas être accepté")
                }
                add(result(id, analysis))
            }
        }
        File("build").mkdirs()
        File("build/local-import-bench.json").writeText(Json.encodeToString(JsonArray.serializer(), results))
    }

    /**
     * Banc « IA locale » (2026-12-13) : texte OCR des photos du propriétaire (dossier privé, ignoré par
     * git ; test sauté s'il est absent). Écrit build/banc-local-texte.json, noté par
     * supabase/selftest/banc-local.js (`node banc-local.js note …`).
     */
    @Test
    fun `analyse locale du texte OCR des photos du proprietaire`() {
        val name = System.getenv("BANC_TEXTE") ?: "recette-risotto-ocr-approx.txt"
        val text = File("../supabase/selftest/images/proprio/$name")
        assumeTrue(text.exists(), "photos du propriétaire absentes")
        val analysis = LocalRecipeTextParser.analyze(OcrTextCleaner.clean(text.readText()))
        val report = buildJsonObject {
            put("candidat", "local")
            put("texte", buildJsonObject { put("recipe", result("risotto", analysis)) })
        }
        File("build").mkdirs()
        File("build/banc-local-texte.json").writeText(Json.encodeToString(JsonObject.serializer(), report))
    }

    private fun result(id: String, analysis: LocalRecipeTextParser.Analysis?): JsonObject = buildJsonObject {
        put("id", id)
        put("complete", analysis?.complete == true)
        val r = analysis?.recipe ?: return@buildJsonObject
        put("title", r.title)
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
