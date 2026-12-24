package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Ingredient
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory

/** Quantités des étapes liées à la liste : mêmes cas que le site (stepQuantities_test.ts). */
class StepQuantitiesTest {

    private val cases: JsonObject =
        Json.parseToJsonElement(javaClass.getResource("/step_quantities.json")!!.readText()).jsonObject

    @TestFactory
    fun `affichage pour le nombre de personnes choisi`(): List<DynamicTest> = cases("display") { case ->
        val factor = case.getValue("factor").jsonPrimitive.double
        StepQuantities.text(
            case.text("text"),
            case.lines("list").map { it!! },
            recipeServings = 4,
            requestedServings = (4 * factor).toInt()
        )
    }

    @TestFactory
    fun `etapes apres une modification de la liste`(): List<DynamicTest> = cases("follow") { case ->
        StepQuantities.follow(case.text("text"), case.lines("before").map { it!! }, case.lines("after"))
    }

    private fun cases(kind: String, actual: (JsonObject) -> String): List<DynamicTest> =
        cases.getValue(kind).jsonArray.map { it.jsonObject }.map { case ->
            dynamicTest(case.text("name")) {
                val previous = QuantityFormatter.language
                QuantityFormatter.language = { "fr" }
                try {
                    assertEquals(case.text("expected"), actual(case))
                } finally {
                    QuantityFormatter.language = previous
                }
            }
        }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.lines(key: String): List<Ingredient?> =
        (getValue(key) as JsonArray).mapIndexed { i, line ->
            if (line is JsonNull) null else ingredient(i, line.jsonPrimitive.content)
        }

    private fun ingredient(position: Int, line: String): Ingredient {
        val parsed = QuantityParser.parse(line)
        return Ingredient(
            id = UUID.randomUUID(),
            position = position,
            group = null,
            quantity = parsed.quantity,
            quantityMax = parsed.quantityMax,
            unit = parsed.unit,
            name = parsed.name,
            note = null,
            originalText = line,
            normalizedName = null,
            customUnit = parsed.customUnit
        )
    }
}
