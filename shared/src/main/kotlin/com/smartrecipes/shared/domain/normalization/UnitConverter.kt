package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem

/** Quantité convertie vers une unité canonique (design §10.4). */
data class ConvertedQuantity(val quantity: Double?, val unit: UnitCode?)

/**
 * Conversion des quantités vers le système préféré à l'import (design §10.4).
 *
 * METRIC : `OZ`/`LB` → g, `CUP`/`FL_OZ` → ml ; `TSP`/`TBSP` conservées.
 * IMPERIAL : g → oz/lb, ml → tsp/tbsp/cup/fl oz selon la grandeur.
 * Aucune conversion masse ↔ volume (pas de table de densité en V1).
 */
object UnitConverter {

    fun convert(quantity: Double?, unit: UnitCode?, target: UnitSystem): ConvertedQuantity {
        if (quantity == null || unit == null) return ConvertedQuantity(quantity, unit)
        return when (unit.dimension) {
            Dimension.COUNT -> ConvertedQuantity(quantity, unit)
            Dimension.MASS -> convertMass(quantity, unit, target)
            Dimension.VOLUME -> convertVolume(quantity, unit, target)
        }
    }

    private fun convertMass(quantity: Double, unit: UnitCode, target: UnitSystem): ConvertedQuantity {
        val grams = quantity * unit.baseFactor
        return when (target) {
            UnitSystem.METRIC ->
                if (unit == UnitCode.OZ || unit == UnitCode.LB) {
                    ConvertedQuantity(grams, UnitCode.G)
                } else {
                    ConvertedQuantity(quantity, unit)
                }
            UnitSystem.IMPERIAL ->
                if (unit == UnitCode.G || unit == UnitCode.KG || unit == UnitCode.MG) {
                    if (grams >= UnitCode.LB.baseFactor) {
                        ConvertedQuantity(grams / UnitCode.LB.baseFactor, UnitCode.LB)
                    } else {
                        ConvertedQuantity(grams / UnitCode.OZ.baseFactor, UnitCode.OZ)
                    }
                } else {
                    ConvertedQuantity(quantity, unit)
                }
        }
    }

    private fun convertVolume(quantity: Double, unit: UnitCode, target: UnitSystem): ConvertedQuantity {
        val millis = quantity * unit.baseFactor
        return when (target) {
            UnitSystem.METRIC ->
                when (unit) {
                    UnitCode.CUP, UnitCode.FL_OZ -> ConvertedQuantity(millis, UnitCode.ML)
                    else -> ConvertedQuantity(quantity, unit) // TSP/TBSP conservées
                }
            UnitSystem.IMPERIAL ->
                when (unit) {
                    UnitCode.ML, UnitCode.CL, UnitCode.DL, UnitCode.L -> toImperialVolume(millis)
                    else -> ConvertedQuantity(quantity, unit)
                }
        }
    }

    private fun toImperialVolume(millis: Double): ConvertedQuantity = when {
        millis >= UnitCode.CUP.baseFactor -> ConvertedQuantity(millis / UnitCode.CUP.baseFactor, UnitCode.CUP)
        millis >= UnitCode.FL_OZ.baseFactor -> ConvertedQuantity(millis / UnitCode.FL_OZ.baseFactor, UnitCode.FL_OZ)
        millis >= UnitCode.TBSP.baseFactor -> ConvertedQuantity(millis / UnitCode.TBSP.baseFactor, UnitCode.TBSP)
        else -> ConvertedQuantity(millis / UnitCode.TSP.baseFactor, UnitCode.TSP)
    }
}
