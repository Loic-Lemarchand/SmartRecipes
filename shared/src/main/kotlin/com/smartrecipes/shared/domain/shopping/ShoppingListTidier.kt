package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.UnitCode

/** Un article de la liste rangée et les articles qu'il remplace (le premier est conservé). */
data class TidyGroup(
    val ids: List<ShoppingItemId>,
    val name: String,
    val quantity: Double?,
    val unit: UnitCode?,
    val aisle: Aisle,
    val note: String?
)

/**
 * Rangement d'une liste par l'IA (design §11.6) : doublons regroupés, noms nettoyés, quantités
 * additionnées, rayons. Null si le service est indisponible : la liste reste alors telle quelle.
 */
interface ShoppingListTidier {
    suspend fun tidy(items: List<ShoppingItem>): List<TidyGroup>?
}
