package com.smartrecipes.shared.domain.model

/**
 * Recette brute renvoyée par la fonction `parse-recipe`, avant normalisation (design §10.2).
 * Les quantités et unités sont encore sous forme textuelle ; `RecipeNormalizer` les convertit.
 */
data class ParsedRecipe(
    val title: String?,
    val description: String?,
    val servings: Int?,
    val prepTimeMin: Int?,
    val cookTimeMin: Int?,
    val totalTimeMin: Int?,
    val difficulty: Difficulty?,
    val cuisine: String?,
    val sourceUrl: String?,
    val sourceName: String?,
    val imageUrl: String?,
    val language: String?,
    val tags: List<String>,
    val ingredients: List<ParsedIngredient>,
    val steps: List<ParsedStep>,
    val confidence: Double,
    /** Régimes certains d'après l'IA (végétarien…), vides pour une extraction déterministe. */
    val dietFlags: Set<DietFlag> = emptySet(),
    /** Conseils, astuces, variantes, conservation : hors des étapes, une ligne par note. */
    val notes: String? = null
)

/** Ingrédient brut : texte complet et champs partiellement extraits. */
data class ParsedIngredient(
    val group: String?,
    val quantity: String?,
    val unit: String?,
    val name: String,
    val note: String?,
    val originalText: String?
)

/** Étape brute : texte, minuteur éventuel déjà fourni par la source. */
data class ParsedStep(
    val text: String,
    val timerSeconds: Int?
)
