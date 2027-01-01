package com.smartrecipes.mobile.files

import android.content.Context
import android.content.Intent
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.normalization.StepQuantities

/**
 * Recette et liste de courses en texte simple, pour « Partager » vers une messagerie ou un e-mail
 * (N12, audit N1). Le fichier `.smartrecipes` reste le partage complet (photos, réimport).
 */
object PlainTextShare {

    /** Libellés traduits, fournis par l'écran (la logique reste testable sans Android). */
    data class RecipeLabels(
        val servings: (Int) -> String,
        val ingredients: String,
        val steps: String,
        val notes: String,
        val source: (String) -> String
    )

    /** Titre, portions, ingrédients (à l'échelle de [servings]) par groupe, étapes numérotées, notes, source. */
    fun recipe(recipe: Recipe, servings: Int?, labels: RecipeLabels, system: UnitSystem = UnitSystem.METRIC): String {
        val wanted = servings?.takeIf { it > 0 } ?: recipe.servings
        val lines = mutableListOf(recipe.title.trim())
        wanted?.takeIf { it > 0 }?.let { lines += labels.servings(it) }
        if (recipe.ingredients.isNotEmpty()) {
            lines += ""
            lines += labels.ingredients
            var group: String? = null
            recipe.ingredients.sortedBy { it.position }.forEach { ingredient ->
                val current = ingredient.group?.trim()?.takeIf { it.isNotEmpty() }
                if (current != null && current != group) lines += current
                group = current
                lines += "- " + IngredientText.line(ingredient, system, recipe.servings, wanted)
            }
        }
        val steps = recipe.steps.sortedBy { it.position }
            .map { StepQuantities.text(recipe, it, wanted, system).trim() }
            .filter { it.isNotEmpty() }
        if (steps.isNotEmpty()) {
            lines += ""
            lines += labels.steps
            steps.forEachIndexed { index, text -> lines += "${index + 1}. $text" }
        }
        recipe.notes?.takeIf { it.isNotBlank() }?.let {
            lines += ""
            lines += labels.notes
            lines += it.trim()
        }
        val source = recipe.sourceUrl?.takeIf { it.isNotBlank() } ?: recipe.sourceName?.takeIf { it.isNotBlank() }
        source?.let {
            lines += ""
            lines += labels.source(it.trim())
        }
        return lines.joinToString("\n")
    }

    /** Articles à acheter, rayon par rayon (dans l'ordre affiché) ; rien si la liste est vide. */
    fun shopping(
        title: String,
        sections: List<Pair<String, List<ShoppingItem>>>,
        system: UnitSystem = UnitSystem.METRIC
    ): String? {
        val filled = sections.filter { (_, items) -> items.isNotEmpty() }
        if (filled.isEmpty()) return null
        val lines = mutableListOf(title)
        filled.forEach { (aisle, items) ->
            lines += ""
            lines += aisle
            items.forEach { item -> lines += "- " + itemLine(item, system) }
        }
        return lines.joinToString("\n")
    }

    internal fun itemLine(item: ShoppingItem, system: UnitSystem = UnitSystem.METRIC): String {
        val quantity = QuantityFormatter.format(item.quantity, item.unit, system)
        return listOf(quantity, item.name.trim(), item.note?.trim().orEmpty())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
    }

    /** Feuille de partage Android (messagerie, e-mail, notes…) avec [text] en texte brut. */
    fun send(context: Context, text: String, subject: String, chooserTitle: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}
