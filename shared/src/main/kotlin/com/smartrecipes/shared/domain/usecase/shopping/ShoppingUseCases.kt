package com.smartrecipes.shared.domain.usecase.shopping

import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.model.ShoppingListId
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.shopping.MergedItem
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import kotlinx.coroutines.flow.Flow

/** Observe les listes de courses (design §11.6). */
class ObserveShoppingLists(private val repository: ShoppingRepository) {
    operator fun invoke(): Flow<List<ShoppingList>> = repository.observeLists()
}

/** Génère (ou complète) une liste de courses à partir de recettes sélectionnées (design §11.6). */
class GenerateShoppingList(private val merger: ShoppingListMerger) {
    operator fun invoke(selections: List<RecipeSelection>, pantryStaples: Set<String>): List<MergedItem> =
        merger.merge(selections = selections, pantryStaples = pantryStaples)
}

/** Coche/décoche un article (PATCH is_checked), design §11.6. */
class ToggleShoppingItemChecked(private val repository: ShoppingRepository) {
    suspend operator fun invoke(itemId: ShoppingItemId, checked: Boolean) =
        repository.setChecked(itemId, checked)
}

/** Identifiant inutilisé ici mais réservé pour les écritures ciblées de liste. */
typealias TargetListId = ShoppingListId
