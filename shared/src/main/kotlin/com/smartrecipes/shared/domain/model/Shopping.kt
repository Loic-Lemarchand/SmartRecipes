package com.smartrecipes.shared.domain.model

import java.time.Instant

/** Liste de courses (design §11.6). Plusieurs listes possibles par utilisateur. */
data class ShoppingList(
    val id: ShoppingListId,
    val ownerId: UserId,
    val name: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Famille qui partage la liste (S28), sinon null. */
    val householdId: java.util.UUID? = null
)

/**
 * Article d'une liste de courses (design §11.6). `isManual` : ajouté à la main (jamais fusionné).
 * `inPantry` : « déjà dans le placard ». `sourceRecipeIds` : recettes à l'origine de l'article.
 */
data class ShoppingItem(
    val id: ShoppingItemId,
    val listId: ShoppingListId,
    val ownerId: UserId,
    val name: String,
    val normalizedName: String,
    val quantity: Double?,
    val unit: UnitCode?,
    val aisle: Aisle,
    val isChecked: Boolean,
    val isManual: Boolean,
    val inPantry: Boolean,
    val note: String?,
    val sourceRecipeIds: List<RecipeId>,
    val createdAt: Instant,
    val updatedAt: Instant
)
