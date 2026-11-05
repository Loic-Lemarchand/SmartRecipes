package com.smartrecipes.shared.domain.model

/**
 * Brouillon d'import prêt pour l'écran de validation (design §10.3). Issu de la normalisation
 * d'un [ParsedRecipe] ; éditable avant enregistrement. `duplicateOfId` : recette similaire
 * détectée (design §10.2 étape 6).
 */
data class ImportDraft(
    val recipe: Recipe,
    val confidence: Double,
    val duplicateOfId: RecipeId?,
    /** Analyse locale de repli (IA indisponible) : à vérifier plus attentivement. */
    val analyzedLocally: Boolean = false,
    /** Photo du plat trouvée sur la page (import de lien), à télécharger comme couverture. */
    val imageUrl: String? = null
)
