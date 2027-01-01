package com.smartrecipes.shared.domain.model

import java.time.Instant
import java.util.UUID

/**
 * État personnel d'une recette (favori, cuisson en cours, ingrédients cochés…), design §11.3.
 * Son id est déterministe (UUID v5 de `ownerId:recipeId`) pour éviter les doublons
 * téléphone/montre (design §4.3).
 */
data class UserRecipeState(
    val id: UUID,
    val ownerId: UserId,
    val recipeId: RecipeId,
    val isFavorite: Boolean,
    val personalRating: Int?,
    val personalNotes: String?,
    val lastCookedAt: Instant?,
    val cookingActive: Boolean,
    val cookingStep: Int?,
    val cookingServings: Int?,
    val checkedIngredientIds: List<IngredientId>,
    val updatedAt: Instant,
    /** Épinglée « à faire » depuis cet instant ; null : pas épinglée. */
    val pinnedAt: Instant? = null
)

/** Appareil ayant réalisé une recette (design §3.3). */
enum class CookDevice { PHONE, WEAR }

/** Historique « Réalisée le … » (design §11.3). Insertion seule, jamais modifiée. */
data class CookEvent(
    val id: CookEventId,
    val ownerId: UserId,
    val recipeId: RecipeId,
    val device: CookDevice,
    val cookedAt: Instant
)
