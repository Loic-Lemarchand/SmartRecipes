package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Formatage d'une quantité pour l'affichage (design §10.4, EX-41, EX-42). La quantité enregistrée
 * n'est jamais modifiée : seul l'affichage change.
 *
 * - mise à l'échelle par (portions demandées / portions de la recette) ;
 * - METRIC : g ≥ 1000 → kg, ml ≥ 1000 → l ; arrondi < 10 → 1 décimale, < 100 → entier, sinon
 *   multiple de 5 ;
 * - IMPERIAL : fractions au ⅛ le plus proche ;
 * - COUNT : arrondi au ½ pour PIECE, à l'entier sinon ;
 * - sans unité ou unité libre (« 3 œufs », « 2 pots ») : au ½ sous 10 (« 4 », pas « 3,8 »), ¼ au
 *   minimum ; l'unité libre s'accorde (« 1 pot », « 2 pots »).
 */
object QuantityFormatter {

    private val UNICODE_EIGHTHS = mapOf(
        1 to "⅛",
        2 to "¼",
        3 to "⅜",
        4 to "½",
        5 to "⅝",
        6 to "¾",
        7 to "⅞"
    )

    /**
     * Formate [quantity] exprimée dans [unit] vers le [system] demandé, mise à l'échelle du
     * ratio de portions. Renvoie texte quantité + unité (ex. « 1,5 kg »), ou chaîne vide si null.
     */
    fun format(
        quantity: Double?,
        unit: UnitCode?,
        system: UnitSystem,
        recipeServings: Int? = null,
        requestedServings: Int? = null,
        customUnit: String? = null
    ): String {
        if (quantity == null) return ""
        val factor = scaleFactor(recipeServings, requestedServings)
        val scaled = quantity * factor

        if (unit == null) {
            val number = formatPlainNumber(scaled, system)
            return if (customUnit.isNullOrBlank()) number else "$number ${agree(customUnit.trim(), scaled)}"
        }

        return when (unit.dimension) {
            Dimension.COUNT -> formatCount(scaled, unit)
            Dimension.MASS, Dimension.VOLUME -> when (system) {
                UnitSystem.METRIC -> formatMetric(scaled, unit)
                UnitSystem.IMPERIAL -> "${formatImperialNumber(scaled)} ${unitLabel(unit)}".trim()
            }
        }
    }

    private fun scaleFactor(recipeServings: Int?, requestedServings: Int?): Double {
        if (recipeServings == null || requestedServings == null || recipeServings <= 0) return 1.0
        return requestedServings.toDouble() / recipeServings.toDouble()
    }

    private fun formatMetric(value: Double, unit: UnitCode): String {
        val (displayValue, displayUnit) = when (unit) {
            UnitCode.G -> if (value >= 1000.0) value / 1000.0 to UnitCode.KG else value to UnitCode.G
            UnitCode.ML -> if (value >= 1000.0) value / 1000.0 to UnitCode.L else value to UnitCode.ML
            else -> value to unit
        }
        return "${roundMetric(displayValue)} ${unitLabel(displayUnit)}".trim()
    }

    private fun roundMetric(value: Double): String = when {
        value < 10.0 -> formatDecimal(roundTo(value, 1))
        value < 100.0 -> value.roundToLong().toString()
        else -> (((value / 5.0).roundToLong()) * 5).toString()
    }

    private fun formatCount(value: Double, unit: UnitCode): String {
        val rounded = if (unit == UnitCode.PIECE) roundTo(value, 2) else value.roundToLong().toDouble()
        val number = if (unit == UnitCode.PIECE) formatHalf(rounded) else rounded.roundToLong().toString()
        return "$number ${unitLabel(unit)}".trim()
    }

    private fun formatPlainNumber(value: Double, system: UnitSystem): String = when {
        system == UnitSystem.IMPERIAL -> formatImperialNumber(value)
        value >= PLAIN_HALVES_LIMIT -> roundMetric(value)
        value > 0.0 && value < QUARTER_FLOOR -> "¼"
        else -> formatHalf(value)
    }

    /**
     * Accorde une unité libre : pluriel à partir de 2 (« pot » → « pots », « morceau » →
     * « morceaux »), singulier en dessous si l'unité est connue au pluriel (« pots » → « pot »).
     */
    internal fun agree(unit: String, value: Double): String {
        val plural = unit.endsWith("s") || unit.endsWith("x")
        return when {
            value >= 2.0 && !plural -> if (unit.endsWith("eau") || unit.endsWith("al")) {
                if (unit.endsWith("al")) unit.dropLast(2) + "aux" else unit + "x"
            } else {
                unit + "s"
            }
            value < 2.0 && plural && UnitCatalog.isCustomUnit(unit) -> when {
                unit.endsWith("eaux") -> unit.dropLast(1)
                unit.endsWith("aux") -> unit.dropLast(3) + "al"
                unit.endsWith("s") && UnitCatalog.isCustomUnit(unit.dropLast(1)) -> unit.dropLast(1)
                else -> unit
            }
            else -> unit
        }
    }

    /** Sous cette valeur, une quantité sans unité est arrondie au ½. */
    private const val PLAIN_HALVES_LIMIT = 10.0

    /** En dessous, « ¼ » plutôt que « 0 ». */
    private const val QUARTER_FLOOR = 0.25

    /** Arrondit au ⅛ le plus proche et rend la fraction en caractères Unicode. */
    private fun formatImperialNumber(value: Double): String {
        val eighths = (value * 8.0).roundToInt()
        val whole = eighths / 8
        val remainder = eighths % 8
        return when {
            remainder == 0 -> whole.toString()
            whole == 0 -> UNICODE_EIGHTHS.getValue(remainder)
            else -> "$whole ${UNICODE_EIGHTHS.getValue(remainder)}"
        }
    }

    private fun formatHalf(value: Double): String {
        val halves = (value * 2.0).roundToInt()
        val whole = halves / 2
        val hasHalf = halves % 2 != 0
        return when {
            !hasHalf -> whole.toString()
            whole == 0 -> "½"
            else -> "$whole ½"
        }
    }

    private fun roundTo(value: Double, decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        return (value * factor).roundToLong() / factor
    }

    private fun formatDecimal(value: Double): String {
        val asLong = value.roundToLong()
        return if (abs(value - asLong) < 1e-9) {
            asLong.toString()
        } else {
            // Virgule décimale (convention fr), une décimale. Locale.ROOT : point garanti avant le
            // remplacement, quels que soient la langue et les chiffres de l'appareil.
            String.format(Locale.ROOT, "%.1f", value).replace('.', ',')
        }
    }

    private fun unitLabel(unit: UnitCode): String = when (unit) {
        UnitCode.G -> "g"
        UnitCode.KG -> "kg"
        UnitCode.MG -> "mg"
        UnitCode.OZ -> "oz"
        UnitCode.LB -> "lb"
        UnitCode.ML -> "ml"
        UnitCode.CL -> "cl"
        UnitCode.DL -> "dl"
        UnitCode.L -> "l"
        UnitCode.TSP -> "c. à c."
        UnitCode.TBSP -> "c. à s."
        UnitCode.CUP -> "tasse"
        UnitCode.FL_OZ -> "fl oz"
        UnitCode.PIECE -> ""
        UnitCode.CLOVE -> "gousse"
        UnitCode.SLICE -> "tranche"
        UnitCode.PACKET -> "sachet"
        UnitCode.BUNCH -> "botte"
        UnitCode.CAN -> "boîte"
        UnitCode.PINCH -> "pincée"
    }
}
