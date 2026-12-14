package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.TidyItemDto
import com.smartrecipes.shared.data.remote.dto.TidyRequestDto
import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.shopping.ShoppingListTidier
import com.smartrecipes.shared.domain.shopping.TidyGroup
import java.util.UUID

/** Rangement de liste par la fonction `tidy-shopping-list` (Gemini), design §11.6. */
class FunctionsShoppingTidier(
    private val functions: FunctionsDataSource,
    private val locale: () -> String = { "fr" }
) : ShoppingListTidier {

    override suspend fun tidy(items: List<ShoppingItem>): List<TidyGroup>? {
        val request = TidyRequestDto(
            items = items.take(MAX_ITEMS).map {
                TidyItemDto(
                    id = it.id.toString(),
                    name = it.name,
                    quantity = it.quantity,
                    unit = it.unit?.name,
                    aisle = it.aisle.name,
                    note = it.note
                )
            },
            locale = locale()
        )
        val response = functions.tidyShoppingList(request) ?: return null
        return response.groups.mapNotNull { group ->
            val ids = group.ids.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }
            if (ids.isEmpty()) return@mapNotNull null
            TidyGroup(
                ids = ids,
                name = group.name,
                quantity = group.quantity,
                unit = group.unit?.let { runCatching { UnitCode.valueOf(it) }.getOrNull() },
                aisle = runCatching { Aisle.valueOf(group.aisle) }.getOrDefault(Aisle.OTHER),
                note = group.note
            )
        }
    }

    private companion object {
        /** Limite du serveur (`MAX_ITEMS` de tidy-shopping-list). */
        const val MAX_ITEMS = 150
    }
}
