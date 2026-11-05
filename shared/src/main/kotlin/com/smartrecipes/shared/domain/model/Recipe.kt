package com.smartrecipes.shared.domain.model

import java.time.Instant

/**
 * Recette (modèle de domaine immuable, design §3.1). Les temps sont en minutes,
 * `timerSeconds` en secondes.
 */
data class Recipe(
    val id: RecipeId,
    val ownerId: UserId,
    val visibility: Visibility,
    val origin: Origin,
    val forkedFromId: RecipeId?,
    val sourceUrl: String?,
    val sourceName: String?,
    val title: String,
    val description: String?,
    val servings: Int?,
    val prepTimeMin: Int?,
    val cookTimeMin: Int?,
    val totalTimeMin: Int?,
    val difficulty: Difficulty?,
    val cuisine: String?,
    val imagePath: String?,
    val thumbPath: String?,
    val tags: List<String>,
    val dietFlags: Set<DietFlag>,
    val language: String?,
    val ingredients: List<Ingredient>,
    val steps: List<Step>,
    val cookedCount: Int,
    val createdAt: Instant,
    val updatedAt: Instant
)

/** Ingrédient d'une recette (design §3.1). `quantityMax` renseigné pour les plages (« 2 à 3 »). */
data class Ingredient(
    val id: IngredientId,
    val position: Int,
    val group: String?,
    val quantity: Double?,
    val quantityMax: Double?,
    val unit: UnitCode?,
    val name: String,
    val note: String?,
    val originalText: String?,
    val normalizedName: String? = null,
    /** Unité hors catalogue gardée telle quelle (« pot », « verre », « poignée »), si [unit] est nul. */
    val customUnit: String? = null
)

/** Étape d'une recette (design §3.1). `timerSeconds` détecté par TimerDetector si absent. */
data class Step(
    val id: StepId,
    val position: Int,
    val text: String,
    val timerSeconds: Int?
)
