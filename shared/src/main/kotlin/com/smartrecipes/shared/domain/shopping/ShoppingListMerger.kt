package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer

/** Sélection d'une recette avec le nombre de portions demandé (design §11.6). */
data class RecipeSelection(val recipe: Recipe, val servings: Int)

/**
 * Article existant d'une liste, utilisé pour la fusion (design §11.6, étape 6).
 */
data class ExistingItem(
    val name: String,
    val normalizedName: String,
    val dimKey: String,
    val quantityBase: Double?,
    val unit: UnitCode?,
    val aisle: Aisle,
    val isChecked: Boolean,
    val isManual: Boolean
)

/** Article calculé à écrire dans la liste (design §11.6). */
data class MergedItem(
    val name: String,
    val normalizedName: String,
    val dimKey: String,
    val quantity: Double?,
    val unit: UnitCode?,
    val aisle: Aisle,
    val note: String?,
    val sourceRecipeIds: List<RecipeId>
)

/**
 * Fusionne les ingrédients de recettes sélectionnées en articles de liste de courses (design §11.6).
 * Pur. Les quantités sont mises à l'échelle des portions, regroupées par (clé, dimension), et
 * fusionnées avec la liste existante selon les règles de l'étape 6.
 */
class ShoppingListMerger(private val aisleClassifier: AisleClassifier) {

    private data class Accumulator(
        var totalBase: Double?,
        var hasQuantity: Boolean,
        val nameCounts: MutableMap<String, Int>,
        val notes: MutableSet<String>,
        val recipeIds: MutableSet<RecipeId>,
        var representativeUnit: UnitCode?
    )

    fun merge(
        selections: List<RecipeSelection>,
        existingItems: List<ExistingItem> = emptyList(),
        pantryStaples: Set<String> = emptySet()
    ): List<MergedItem> {
        val groups = LinkedHashMap<Pair<String, String>, Accumulator>()

        for (selection in selections) {
            val factor = scaleFactor(selection)
            for (ingredient in selection.recipe.ingredients) {
                val key = ingredient.normalizedName?.takeIf { it.isNotBlank() }
                    ?: IngredientNameNormalizer.normalize(ingredient.name)
                if (key.isBlank() || key in pantryStaples) continue

                val scaledQuantity = ingredient.quantity?.times(factor)
                val dimKey = dimensionKey(ingredient.unit, scaledQuantity)
                val baseValue = baseValue(scaledQuantity, ingredient.unit)

                val accumulator = groups.getOrPut(key to dimKey) {
                    Accumulator(null, false, mutableMapOf(), mutableSetOf(), mutableSetOf(), ingredient.unit)
                }
                accumulate(
                    accumulator,
                    baseValue,
                    ingredient.name,
                    ingredient.note,
                    selection.recipe.id,
                    ingredient.unit
                )
            }
        }

        val merged = groups.map { (groupKey, acc) -> toMergedItem(groupKey, acc) }
        return applyExisting(merged, existingItems)
    }

    private fun scaleFactor(selection: RecipeSelection): Double {
        val recipeServings = selection.recipe.servings
        return if (recipeServings == null || recipeServings <= 0) {
            1.0
        } else {
            selection.servings.toDouble() / recipeServings.toDouble()
        }
    }

    companion object {
        /** Clé de dimension d'un article : masse et volume se cumulent, les comptes par unité. */
        fun dimensionKey(unit: UnitCode?, quantity: Double?): String = when {
            quantity == null || unit == null -> "NONE"
            unit.dimension == Dimension.MASS -> "MASS"
            unit.dimension == Dimension.VOLUME -> "VOLUME"
            else -> "COUNT:${unit.name}"
        }

        /** Quantité affichée d'un total en unités de base : g/kg, ml/l, sinon l'unité de comptage. */
        fun display(dimKey: String, totalBase: Double, fallbackUnit: UnitCode?): Pair<Double?, UnitCode?> = when {
            dimKey == "MASS" ->
                if (totalBase >= 1000.0) totalBase / UnitCode.KG.baseFactor to UnitCode.KG else totalBase to UnitCode.G
            dimKey == "VOLUME" ->
                if (totalBase >= 1000.0) totalBase / UnitCode.L.baseFactor to UnitCode.L else totalBase to UnitCode.ML
            else -> totalBase to fallbackUnit
        }
    }

    private fun baseValue(quantity: Double?, unit: UnitCode?): Double? {
        if (quantity == null || unit == null) return null
        return quantity * unit.baseFactor
    }

    private fun accumulate(
        acc: Accumulator,
        baseValue: Double?,
        name: String,
        note: String?,
        recipeId: RecipeId,
        unit: UnitCode?
    ) {
        if (baseValue != null) {
            acc.totalBase = (acc.totalBase ?: 0.0) + baseValue
            acc.hasQuantity = true
            if (acc.representativeUnit == null) acc.representativeUnit = unit
        }
        val displayName = name.trim()
        if (displayName.isNotEmpty()) acc.nameCounts.merge(displayName, 1, Int::plus)
        note?.takeIf { it.isNotBlank() }?.let { acc.notes.add(it.trim()) }
        acc.recipeIds.add(recipeId)
    }

    private fun toMergedItem(groupKey: Pair<String, String>, acc: Accumulator): MergedItem {
        val (normalizedName, dimKey) = groupKey
        val displayName = acc.nameCounts.maxByOrNull { it.value }?.key ?: normalizedName
        val (quantity, unit) = displayQuantity(dimKey, acc)
        return MergedItem(
            name = displayName,
            normalizedName = normalizedName,
            dimKey = dimKey,
            quantity = quantity,
            unit = unit,
            aisle = aisleClassifier.classify(normalizedName),
            note = acc.notes.takeIf { it.isNotEmpty() }?.joinToString(" ; "),
            sourceRecipeIds = acc.recipeIds.toList()
        )
    }

    private fun displayQuantity(dimKey: String, acc: Accumulator): Pair<Double?, UnitCode?> {
        if (!acc.hasQuantity || acc.totalBase == null) return null to null
        val total = acc.totalBase!!
        return when {
            dimKey == "MASS" ->
                if (total >= 1000.0) total / UnitCode.KG.baseFactor to UnitCode.KG else total to UnitCode.G
            dimKey == "VOLUME" ->
                if (total >= 1000.0) total / UnitCode.L.baseFactor to UnitCode.L else total to UnitCode.ML
            dimKey.startsWith("COUNT:") -> total to acc.representativeUnit
            else -> null to null
        }
    }

    /** Étape 6 : fusion avec les articles existants. */
    private fun applyExisting(merged: List<MergedItem>, existing: List<ExistingItem>): List<MergedItem> {
        if (existing.isEmpty()) return merged
        val result = mutableListOf<MergedItem>()
        for (item in merged) {
            val target = existing.firstOrNull {
                !it.isManual && !it.isChecked &&
                    it.normalizedName == item.normalizedName && it.dimKey == item.dimKey
            }
            if (target != null && item.quantity != null && target.quantityBase != null) {
                val addedBase = (item.quantity * (item.unit?.baseFactor ?: 1.0)) + target.quantityBase
                val (quantity, unit) = reDisplay(item.dimKey, addedBase, item.unit)
                result.add(item.copy(quantity = quantity, unit = unit))
            } else {
                // Article existant coché → nouvelle ligne pour le complément ; sinon nouvelle ligne.
                result.add(item)
            }
        }
        return result
    }

    private fun reDisplay(dimKey: String, totalBase: Double, fallbackUnit: UnitCode?): Pair<Double?, UnitCode?> =
        display(dimKey, totalBase, fallbackUnit)
}
