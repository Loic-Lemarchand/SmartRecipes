package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.ParsedIngredient
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import java.util.UUID

/**
 * Ingrédients et étapes normalisés, prêts à alimenter un `Recipe` (design §10.2 étape 4).
 */
data class NormalizedRecipeContent(
    val title: String,
    val tags: List<String>,
    val ingredients: List<Ingredient>,
    val steps: List<Step>
)

/**
 * Orchestre la normalisation d'un [ParsedRecipe] (design §10.2 étape 4) :
 * découpe des ingrédients bruts, conversion vers le système préféré, `normalizedName`,
 * détection des minuteurs, nettoyage des tags et titres.
 *
 * Fonction pure : les identifiants sont fournis par [idProvider] (injectable pour les tests).
 */
object RecipeNormalizer {

    private const val MAX_TAGS = 30
    private const val MAX_CUSTOM_UNIT = 20

    fun normalize(
        parsed: ParsedRecipe,
        targetSystem: UnitSystem,
        idProvider: () -> UUID = { UUID.randomUUID() }
    ): NormalizedRecipeContent {
        val title = TextNormalization.collapseSpaces(parsed.title.orEmpty())
        val tags = normalizeTags(parsed.tags)
        val ingredients = parsed.ingredients.mapIndexed { index, raw ->
            normalizeIngredient(raw, index, targetSystem, idProvider())
        }
        val steps = parsed.steps.mapIndexed { index, raw ->
            Step(
                id = idProvider(),
                position = index,
                text = TextNormalization.collapseSpaces(raw.text),
                timerSeconds = raw.timerSeconds ?: TimerDetector.detect(raw.text)
            )
        }
        return NormalizedRecipeContent(title, tags, ingredients, steps)
    }

    private fun normalizeIngredient(
        raw: ParsedIngredient,
        position: Int,
        targetSystem: UnitSystem,
        id: UUID
    ): Ingredient {
        val hasStructuredQuantity = !raw.quantity.isNullOrBlank()

        val quantity: Double?
        val quantityMax: Double?
        val unit: UnitCode?
        val name: String
        val parsedNote: String?
        val customUnit: String?

        if (hasStructuredQuantity) {
            // Champs structurés (cas déjà séparés par la source).
            val parsedQuantity = QuantityParser.parse(raw.quantity!!)
            quantity = parsedQuantity.quantity
            quantityMax = parsedQuantity.quantityMax
            unit = UnitCatalog.resolve(raw.unit)
            name = TextNormalization.collapseSpaces(raw.name)
            parsedNote = null
            // Unité fournie mais hors catalogue (« pots ») : gardée avec la quantité si elle est courte.
            customUnit = raw.unit?.trim()?.lowercase()
                ?.takeIf { unit == null && it.isNotEmpty() && it.length <= MAX_CUSTOM_UNIT }
        } else {
            // Cas JSON-LD : le nom commence par une quantité ; on le découpe.
            val parsed = QuantityParser.parse(raw.name)
            quantity = parsed.quantity
            quantityMax = parsed.quantityMax
            unit = parsed.unit
            name = parsed.name.ifBlank { TextNormalization.collapseSpaces(raw.name) }
            parsedNote = parsed.note
            customUnit = parsed.customUnit
        }

        val converted = UnitConverter.convert(quantity, unit, targetSystem)
        // Unité fournie mais non reconnue : conservée en texte dans note (design §10.2 étape 4).
        val note = buildNote(raw.note, raw.unit.takeIf { customUnit == null }, unit, hasStructuredQuantity, parsedNote)

        return Ingredient(
            id = id,
            position = position,
            group = raw.group?.let { TextNormalization.collapseSpaces(it) }?.ifBlank { null },
            quantity = converted.quantity,
            quantityMax = quantityMax,
            unit = converted.unit,
            name = name,
            note = note,
            originalText = raw.originalText ?: raw.name,
            normalizedName = IngredientNameNormalizer.normalize(name),
            customUnit = customUnit
        )
    }

    private fun buildNote(
        existingNote: String?,
        rawUnit: String?,
        resolvedUnit: UnitCode?,
        hasStructuredQuantity: Boolean,
        parsedNote: String?
    ): String? {
        val parts = mutableListOf<String>()
        existingNote?.takeIf { it.isNotBlank() }?.let { parts.add(it.trim()) }
        parsedNote?.takeIf { it.isNotBlank() }?.let { parts.add(it.trim()) }
        // Unité structurée fournie mais non reconnue : on la conserve en note.
        if (hasStructuredQuantity && !rawUnit.isNullOrBlank() && resolvedUnit == null) {
            parts.add(rawUnit.trim())
        }
        return parts.distinct().joinToString(" ").ifBlank { null }
    }

    private fun normalizeTags(tags: List<String>): List<String> = TagVocabulary.clean(tags, MAX_TAGS)
}
