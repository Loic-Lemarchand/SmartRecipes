package com.smartrecipes.shared.domain.model

import java.time.Instant

/**
 * Collection de recettes (design §11.4). `smartFilter` non nul => collection intelligente
 * (contenu dérivé d'un LibraryFilter sérialisé, sans ajout manuel).
 */
data class RecipeCollection(
    val id: CollectionId,
    val ownerId: UserId,
    val name: String,
    val emoji: String?,
    val color: String?,
    val coverRecipeId: RecipeId?,
    val position: Double,
    val smartFilter: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)
