package com.smartrecipes.shared.domain.ai

import kotlin.math.roundToInt

/**
 * Nutrition de la semaine planifiée (2026-12-07), par personne : chaque repas compte une part de
 * sa recette ([NutritionEstimate] est déjà par personne). Répartition de l'énergie entre protéines,
 * glucides et lipides, comparée aux repères usuels pour un adulte (protéines 10–20 %, glucides
 * 40–55 %, lipides 35–40 %). Une estimation, pas un avis médical. Pur et testable.
 */
data class WeekNutrition(
    /** Repas comptés (dont la nutrition est connue) et repas prévus. */
    val counted: Int,
    val planned: Int,
    val kcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val fiberG: Int,
    /** Part de l'énergie (0–100) apportée par chaque nutriment. */
    val proteinPct: Int,
    val carbsPct: Int,
    val fatPct: Int
) {
    val complete: Boolean get() = counted == planned

    fun proteinStatus() = status(proteinPct, PROTEIN_RANGE)
    fun carbsStatus() = status(carbsPct, CARBS_RANGE)
    fun fatStatus() = status(fatPct, FAT_RANGE)

    enum class Status { LOW, OK, HIGH }

    companion object {
        val PROTEIN_RANGE = 10..20
        val CARBS_RANGE = 40..55
        val FAT_RANGE = 35..40
        private const val KCAL_PER_G_PROTEIN = 4
        private const val KCAL_PER_G_CARBS = 4
        private const val KCAL_PER_G_FAT = 9

        private fun status(pct: Int, range: IntRange) = when {
            pct < range.first -> Status.LOW
            pct > range.last -> Status.HIGH
            else -> Status.OK
        }

        /** [meals] : estimation de chaque repas prévu, null si inconnue. Null si aucun repas n'est connu. */
        fun of(meals: List<NutritionEstimate?>): WeekNutrition? {
            val known = meals.filterNotNull()
            if (known.isEmpty()) return null
            val protein = known.sumOf { it.proteinG }
            val carbs = known.sumOf { it.carbsG }
            val fat = known.sumOf { it.fatG }
            val energy = (protein * KCAL_PER_G_PROTEIN + carbs * KCAL_PER_G_CARBS + fat * KCAL_PER_G_FAT)
                .coerceAtLeast(1)
            fun pct(kcal: Int) = (kcal * 100.0 / energy).roundToInt()
            return WeekNutrition(
                counted = known.size,
                planned = meals.size,
                kcal = known.sumOf { it.kcal },
                proteinG = protein,
                carbsG = carbs,
                fatG = fat,
                fiberG = known.sumOf { it.fiberG },
                proteinPct = pct(protein * KCAL_PER_G_PROTEIN),
                carbsPct = pct(carbs * KCAL_PER_G_CARBS),
                fatPct = pct(fat * KCAL_PER_G_FAT)
            )
        }
    }
}
