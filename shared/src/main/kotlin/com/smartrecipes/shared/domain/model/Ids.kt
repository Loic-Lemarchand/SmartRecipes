package com.smartrecipes.shared.domain.model

import java.util.UUID

/**
 * Alias d'identifiants du domaine. Les identifiants sont des UUID générés sur l'appareil
 * (UUID v4), ce qui permet la création hors ligne (design §3.1). Les alias restent de simples
 * [UUID] : ils documentent l'intention sans coût d'enveloppe.
 */
typealias RecipeId = UUID
typealias IngredientId = UUID
typealias StepId = UUID
typealias UserId = UUID
typealias CollectionId = UUID
typealias ShoppingListId = UUID
typealias ShoppingItemId = UUID
typealias CookEventId = UUID
typealias DeviceSessionId = UUID
