package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.TitleSimilarity

/**
 * Preuve qu'une recette dérivée (FORK) est substantiellement modifiée et correctement attribuée
 * (design §3.2, H2). Le calcul est codé et testé en V1 mais inutilisé tant que le flag
 * communautaire est faux.
 *
 * @param hasAttribution l'attribution à la recette d'origine est présente.
 * @param originalIngredientNames noms d'ingrédients de la recette d'origine.
 * @param forkedIngredientNames noms d'ingrédients de la recette dérivée.
 * @param originalSteps textes d'étapes d'origine.
 * @param forkedSteps textes d'étapes de la recette dérivée.
 */
data class ForkEvidence(
    val hasAttribution: Boolean,
    val originalIngredientNames: List<String>,
    val forkedIngredientNames: List<String>,
    val originalSteps: List<String>,
    val forkedSteps: List<String>
) {
    /**
     * Vrai si la distance de Jaccard entre ensembles de noms normalisés ≥ 0,30, OU si au moins
     * 50 % des étapes ont une similarité (Jaro-Winkler) < 0,70 avec l'étape d'origine la plus proche.
     */
    fun isSubstantiallyModified(): Boolean = jaccardDistance() >= JACCARD_THRESHOLD || stepsSufficientlyDifferent()

    private fun jaccardDistance(): Double {
        val a = originalIngredientNames.map {
            IngredientNameNormalizer.normalize(
                it
            )
        }.filter { it.isNotBlank() }.toSet()
        val b = forkedIngredientNames.map { IngredientNameNormalizer.normalize(it) }.filter { it.isNotBlank() }.toSet()
        if (a.isEmpty() && b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        val similarity = if (union == 0.0) 1.0 else intersection / union
        return 1.0 - similarity
    }

    private fun stepsSufficientlyDifferent(): Boolean {
        if (forkedSteps.isEmpty()) return false
        val changed = forkedSteps.count { forked ->
            val bestSimilarity = originalSteps.maxOfOrNull { original ->
                TitleSimilarity.jaroWinkler(
                    TitleSimilarity.normalizeTitle(forked),
                    TitleSimilarity.normalizeTitle(original)
                )
            } ?: 0.0
            bestSimilarity < STEP_SIMILARITY_THRESHOLD
        }
        return changed.toDouble() / forkedSteps.size >= STEP_CHANGED_RATIO
    }

    companion object {
        private const val JACCARD_THRESHOLD = 0.30
        private const val STEP_SIMILARITY_THRESHOLD = 0.70
        private const val STEP_CHANGED_RATIO = 0.50
    }
}
