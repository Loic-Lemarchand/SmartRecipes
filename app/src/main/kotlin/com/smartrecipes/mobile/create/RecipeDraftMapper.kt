package com.smartrecipes.mobile.create

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.QuantityParser
import com.smartrecipes.shared.domain.normalization.TimerDetector
import java.util.UUID

/**
 * Passage entre les lignes de l'éditeur et les ingrédients / étapes du domaine (design §10.5).
 * Une ligne « Pâte : » est un titre de section : elle devient le `group` des ingrédients suivants.
 * Une ligne inchangée garde l'ingrédient d'origine tel quel ; une ligne modifiée ou nouvelle est
 * analysée par [QuantityParser] (quantité, unité, nom) en gardant le texte saisi.
 */
object RecipeDraftMapper {

    /** Ingrédients → lignes, avec un titre à chaque changement de section. */
    fun ingredientLines(ingredients: List<Ingredient>): List<EditorLine> {
        val lines = mutableListOf<EditorLine>()
        var group: String? = null
        ingredients.sortedBy { it.position }.forEach { ingredient ->
            if (ingredient.group != null && ingredient.group != group) lines += EditorLine("${ingredient.group}:")
            group = ingredient.group
            lines += EditorLine(textOf(ingredient), sourceId = ingredient.id)
        }
        return lines
    }

    fun stepLines(steps: List<Step>): List<EditorLine> =
        steps.sortedBy { it.position }.map { EditorLine(it.text, sourceId = it.id) }

    /** Lignes → ingrédients (positions continues, sections appliquées). */
    fun ingredients(lines: List<EditorLine>, originals: List<Ingredient>): List<Ingredient> {
        val byId = originals.associateBy { it.id }
        var group: String? = null
        val result = mutableListOf<Ingredient>()
        LineListEditing.cleaned(lines).forEach { line ->
            if (line.isHeader) {
                group = line.text.removeSuffix(":").trim().ifEmpty { null }
                return@forEach
            }
            val position = result.size
            val original = line.sourceId?.let(byId::get)
            result += if (original != null && unchanged(original, line.text, group)) {
                original.copy(position = position)
            } else {
                parse(line.text, id = line.sourceId ?: UUID.randomUUID(), position = position, group = group)
            }
        }
        return result
    }

    /** Lignes → étapes ; un minuteur est détecté dans le texte (« cuire 20 min »). */
    fun steps(lines: List<EditorLine>, originals: List<Step>): List<Step> {
        val byId = originals.associateBy { it.id }
        return LineListEditing.cleaned(lines).filterNot { it.isHeader }.mapIndexed { position, line ->
            val original = line.sourceId?.let(byId::get)
            if (original != null && original.text == line.text) {
                original.copy(position = position)
            } else {
                Step(
                    id = line.sourceId ?: UUID.randomUUID(),
                    position = position,
                    text = line.text,
                    timerSeconds = TimerDetector.detect(line.text)
                )
            }
        }
    }

    /**
     * Texte affiché d'un ingrédient : le texte saisi s'il porte la même quantité, sinon quantité +
     * unité + nom (« 3 pots de farine »). Une recette importée par l'IA n'a souvent que le nom
     * en texte d'origine : afficher ce texte ferait disparaître les quantités dans l'éditeur.
     */
    fun textOf(ingredient: Ingredient): String {
        val original = ingredient.originalText?.trim()?.takeIf { it.isNotBlank() }
        if (original != null && QuantityParser.parse(original).quantity == ingredient.quantity) return original
        return IngredientText.line(ingredient)
    }

    /** Même texte, même section, et déjà analysé : l'ingrédient d'origine est conservé tel quel. */
    private fun unchanged(original: Ingredient, text: String, group: String?): Boolean =
        textOf(original) == text && original.group == group && !needsParsing(original)

    /** Ingrédient enregistré sans analyse (ancienne saisie) alors que son texte a une quantité. */
    private fun needsParsing(ingredient: Ingredient): Boolean =
        ingredient.quantity == null && ingredient.unit == null &&
            ingredient.originalText?.let { QuantityParser.parse(it).quantity != null } == true

    private fun parse(text: String, id: UUID, position: Int, group: String?): Ingredient {
        val parsed = QuantityParser.parse(text)
        val name = parsed.name.ifBlank { text }
        return Ingredient(
            id = id,
            position = position,
            group = group,
            quantity = parsed.quantity,
            quantityMax = parsed.quantityMax,
            unit = parsed.unit,
            name = name,
            note = parsed.note,
            originalText = text,
            normalizedName = IngredientNameNormalizer.normalize(name),
            customUnit = parsed.customUnit
        )
    }
}
