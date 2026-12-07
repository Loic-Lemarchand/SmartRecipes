package com.smartrecipes.shared.domain.fridge

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.TitleSimilarity

/** Résultat « Mon frigo » pour une recette (design §11.2). */
data class FridgeMatch(
    val recipeId: RecipeId,
    val matchedCount: Int,
    val missingCount: Int,
    /** Ingrédients manquants (position dans la recette), à ajouter aux courses. */
    val missingIngredientIds: List<java.util.UUID> = emptyList()
)

/**
 * Associe des recettes aux ingrédients disponibles (design §11.2). Un ingrédient est « disponible »
 * si son nom normalisé est égal à une entrée, la contient comme mot entier, ou a une similarité
 * Jaro-Winkler ≥ 0,92. Les ingrédients de base et les `pantryStaples` sont réputés disponibles.
 * Calcul local pur.
 */
class FridgeMatcher(
    basics: Set<String> = DEFAULT_BASICS
) {
    private val normalizedBasics: Set<String> =
        basics.map { IngredientNameNormalizer.normalize(it) }.toSet()

    /**
     * Renvoie les recettes avec au moins une correspondance, triées par ingrédients manquants
     * croissant puis par correspondances décroissantes.
     */
    fun match(
        recipes: List<Recipe>,
        fridgeEntries: List<String>,
        pantryStaples: Set<String> = emptySet()
    ): List<FridgeMatch> {
        val available = buildSet {
            addAll(normalizedBasics)
            addAll(pantryStaples.map { IngredientNameNormalizer.normalize(it) })
            addAll(fridgeEntries.map { IngredientNameNormalizer.normalize(it) })
        }.filter { it.isNotBlank() }.toSet()

        return recipes.mapNotNull { recipe ->
            var matched = 0
            var missing = 0
            val missingIds = mutableListOf<java.util.UUID>()
            for (ingredient in recipe.ingredients) {
                val name = ingredient.normalizedName ?: IngredientNameNormalizer.normalize(ingredient.name)
                if (name.isBlank()) continue
                if (isAvailable(name, available)) {
                    matched++
                } else {
                    missing++
                    missingIds += ingredient.id
                }
            }
            if (matched == 0) null else FridgeMatch(recipe.id, matched, missing, missingIds)
        }.sortedWith(compareBy({ it.missingCount }, { -it.matchedCount }))
    }

    /** [name] (nom normalisé d'un ingrédient) est parmi [fridgeEntries] (saisies libres de Mon frigo). */
    fun isAvailable(name: String, fridgeEntries: List<String>): Boolean = isAvailable(
        name,
        fridgeEntries.map { IngredientNameNormalizer.normalize(it) }.filter { it.isNotBlank() }.toSet()
    )

    private fun isAvailable(name: String, available: Set<String>): Boolean {
        if (name in available) return true
        for (entry in available) {
            if (containsWord(name, entry) || containsWord(entry, name)) return true
            if (TitleSimilarity.jaroWinkler(name, entry) >= SIMILARITY_THRESHOLD) return true
        }
        return false
    }

    private fun containsWord(haystack: String, needle: String): Boolean {
        if (needle.isEmpty()) return false
        val index = haystack.indexOf(needle)
        if (index < 0) return false
        val before = index - 1
        val after = index + needle.length
        val boundaryBefore = before < 0 || !haystack[before].isLetterOrDigit()
        val boundaryAfter = after >= haystack.length || !haystack[after].isLetterOrDigit()
        return boundaryBefore && boundaryAfter
    }

    companion object {
        private const val SIMILARITY_THRESHOLD = 0.92

        /** Ingrédients de base réputés toujours disponibles (design §11.2). */
        val DEFAULT_BASICS = setOf("sel", "poivre", "eau", "huile", "sucre")
    }
}
