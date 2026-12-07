package com.smartrecipes.shared.domain.pricing

import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer

/** Une quantité d'ingrédient à chiffrer (ligne de recette ou article de la liste). */
data class PriceQuery(
    val name: String,
    val normalizedName: String,
    val quantity: Double?,
    val quantityMax: Double? = null,
    val unit: UnitCode?,
    val customUnit: String? = null
)

/** Résultat pour une ligne : estimée (coût), volontairement ignorée, ou non estimée. */
sealed interface LineCost {
    val name: String

    data class Estimated(override val name: String, val cost: Double, val entry: PriceEntry) : LineCost
    data class Skipped(override val name: String) : LineCost
    data class Unknown(override val name: String) : LineCost
}

/** Coût estimé d'un ensemble de lignes (une recette, la liste de courses). */
data class CostEstimate(
    val total: Double,
    /** Coût par personne (recette), sinon null. */
    val perServing: Double?,
    val servings: Int?,
    val lines: List<LineCost>
) {
    val estimated: Int get() = lines.count { it is LineCost.Estimated }

    /** Lignes à chiffrer (hors sel, poivre, eau…). */
    val considered: Int get() = lines.count { it !is LineCost.Skipped }
    val unknown: Int get() = lines.count { it is LineCost.Unknown }
    val coverage: Double get() = if (considered == 0) 0.0 else estimated.toDouble() / considered

    /** Source la moins sûre parmi celles utilisées. */
    val sources: Set<PriceSource>
        get() = lines.filterIsInstance<LineCost.Estimated>().map { it.entry.source }.toSet()

    /** Affichable : au moins 60 % des lignes chiffrées (sinon le total serait trompeur, trop bas). */
    val displayable: Boolean get() = estimated > 0 && coverage >= MIN_COVERAGE

    companion object {
        const val MIN_COVERAGE = 0.6
    }
}

/**
 * Estimation du coût (prix moyens nationaux) : conversion de la quantité vers l'unité du prix
 * (kilo, litre, pièce), avec poids moyens et densités du catalogue et quelques équivalences par
 * défaut. Introuvable ou non convertible : « non estimé », jamais d'erreur. Pur et testable.
 */
class CostEstimator(
    private val catalog: PriceCatalog,
    /** Prix saisis par l'utilisateur, par clé d'ingrédient (euros par unité de [PriceEntry.basis]). */
    private val userPrices: Map<String, Double> = emptyMap()
) {

    fun line(query: PriceQuery, factor: Double = 1.0): LineCost {
        val found = catalog.find(query.normalizedName) ?: return LineCost.Unknown(query.name)
        if (found.skip) return LineCost.Skipped(query.name)
        val entry = userPrices[found.key]?.let { found.copy(price = it, source = PriceSource.USER) } ?: found
        val price = entry.price ?: return LineCost.Unknown(query.name)
        val amount = amountIn(entry, query) ?: return LineCost.Unknown(query.name)
        return LineCost.Estimated(query.name, amount * price * factor, entry)
    }

    /** Recette pour [servings] personnes (portions de la recette si nul ; quantités telles quelles sinon). */
    fun recipe(recipe: Recipe, servings: Int?): CostEstimate {
        val base = recipe.servings?.takeIf { it > 0 }
        val people = servings?.takeIf { it > 0 } ?: base
        val factor = if (base != null && people != null) people.toDouble() / base else 1.0
        val lines = recipe.ingredients.filter { it.name.isNotBlank() }.map { ing ->
            line(
                PriceQuery(
                    name = ing.name,
                    normalizedName = ing.normalizedName?.takeIf { it.isNotBlank() }
                        ?: IngredientNameNormalizer.normalize(ing.name),
                    quantity = ing.quantity,
                    quantityMax = ing.quantityMax,
                    unit = ing.unit,
                    customUnit = ing.customUnit
                ),
                factor
            )
        }
        val total = lines.filterIsInstance<LineCost.Estimated>().sumOf { it.cost }
        return CostEstimate(total, people?.let { total / it }, people, lines)
    }

    /** Articles à acheter de la liste (non cochés). */
    fun shopping(items: List<ShoppingItem>): CostEstimate {
        val lines = items.filter { !it.isChecked }.map { item ->
            line(PriceQuery(item.name, item.normalizedName, item.quantity, null, item.unit))
        }
        return CostEstimate(lines.filterIsInstance<LineCost.Estimated>().sumOf { it.cost }, null, null, lines)
    }

    /** Quantité exprimée dans l'unité du prix ; null si non convertible. */
    private fun amountIn(entry: PriceEntry, query: PriceQuery): Double? {
        val q = query.quantity ?: return null
        val quantity = query.quantityMax?.takeIf { it > q }?.let { (q + it) / 2 } ?: q
        if (quantity <= 0) return null
        val unit = query.unit
        val custom = query.customUnit?.let { IngredientNameNormalizer.normalize(it) }?.let(CUSTOM_UNITS::get)
        val grams: Double?
        val millilitres: Double?
        val pieces: Double?
        when {
            unit?.dimension == Dimension.MASS -> {
                grams = quantity * unit.baseFactor
                millilitres = null
                pieces = null
            }
            unit?.dimension == Dimension.VOLUME -> {
                grams = null
                millilitres = quantity * unit.baseFactor
                pieces = null
            }
            unit == null && custom != null -> {
                grams = custom.grams?.times(quantity)
                millilitres = custom.millilitres?.times(quantity)
                pieces = null
            }
            unit == null || unit == UnitCode.PIECE -> {
                grams = null
                millilitres = null
                pieces = quantity
            }
            else -> {
                grams = COUNT_GRAMS[unit]?.times(quantity)
                millilitres = null
                pieces = null
            }
        }
        return when (entry.basis) {
            PriceBasis.KG -> grams?.div(GRAMS_PER_KG)
                ?: millilitres?.let { ml -> entry.densityGPerMl?.let { ml * it / GRAMS_PER_KG } }
                ?: pieces?.let { p -> entry.pieceGrams?.let { p * it / GRAMS_PER_KG } }
            PriceBasis.L -> millilitres?.div(ML_PER_L)
                ?: grams?.let { g -> entry.densityGPerMl?.let { g / it / ML_PER_L } }
            PriceBasis.PIECE ->
                pieces
                    ?: grams?.let { g -> entry.pieceGrams?.let { g / it } }
        }
    }

    private class Equivalent(val grams: Double? = null, val millilitres: Double? = null)

    private companion object {
        const val GRAMS_PER_KG = 1000.0
        const val ML_PER_L = 1000.0

        /** Unités de comptage converties par défaut (gousse d'ail ≈ 5 g, boîte ≈ 400 g…). */
        val COUNT_GRAMS = mapOf(
            UnitCode.CLOVE to 5.0,
            UnitCode.PINCH to 0.5,
            UnitCode.BUNCH to 50.0,
            UnitCode.CAN to 400.0,
            UnitCode.SLICE to 30.0
        )

        /** Unités hors catalogue (« 2 pots de yaourt », « 1 verre de lait »). */
        val CUSTOM_UNITS = mapOf(
            "pot" to Equivalent(grams = 125.0),
            "verre" to Equivalent(millilitres = 200.0),
            "tranche" to Equivalent(grams = 30.0),
            "poignee" to Equivalent(grams = 30.0),
            "brin" to Equivalent(grams = 2.0),
            "feuille" to Equivalent(grams = 1.0),
            "bol" to Equivalent(millilitres = 250.0),
            "tasse" to Equivalent(millilitres = 240.0)
        )
    }
}
