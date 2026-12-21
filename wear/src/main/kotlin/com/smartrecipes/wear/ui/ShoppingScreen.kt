package com.smartrecipes.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.wear.R

private fun aisleName(aisle: Aisle): Int = when (aisle) {
    Aisle.PRODUCE -> R.string.watch_aisle_produce
    Aisle.MEAT_FISH -> R.string.watch_aisle_meat_fish
    Aisle.DAIRY -> R.string.watch_aisle_dairy
    Aisle.BAKERY -> R.string.watch_aisle_bakery
    Aisle.GROCERY -> R.string.watch_aisle_grocery
    Aisle.SPICES -> R.string.watch_aisle_spices
    Aisle.FROZEN -> R.string.watch_aisle_frozen
    Aisle.DRINKS -> R.string.watch_aisle_drinks
    Aisle.HOUSEHOLD -> R.string.watch_aisle_household
    Aisle.OTHER -> R.string.watch_aisle_other
}

/** Liste de courses en cours (EX-77), rangée par rayon ; ce qui est pris descend dans « Dans le panier ». */
@Composable
fun ShoppingScreen(items: List<ShoppingItem>?, onToggle: (ShoppingItem) -> Unit) {
    val byAisle = remember(items) { items.orEmpty().filterNot { it.isChecked }.groupBy { it.aisle }.toSortedMap() }
    val inCart = remember(items) { items.orEmpty().filter { it.isChecked } }
    WatchList {
        header(UiText.of(R.string.watch_shopping), key = "title")
        val left = items.orEmpty().size - inCart.size
        when {
            items == null -> note(UiText.of(R.string.watch_loading))
            items.isEmpty() -> note(UiText.of(R.string.watch_list_empty))
            left == 0 -> note(UiText.of(R.string.watch_left_to_buy_none))
            else -> note(UiText.Plural(R.plurals.watch_left_to_buy, left))
        }
        byAisle.forEach { (aisle, content) ->
            header(UiText.of(aisleName(aisle)), key = aisle.name)
            shoppingRows(content, onToggle)
        }
        if (inCart.isNotEmpty()) {
            header(UiText.of(R.string.watch_in_cart), key = "cart")
            shoppingRows(inCart, onToggle)
        }
    }
}

private fun TransformingLazyColumnScope.shoppingRows(items: List<ShoppingItem>, onToggle: (ShoppingItem) -> Unit) =
    items(count = items.size, key = { items[it].id.toString() }, contentType = { "item" }) { index ->
        val item = items[index]
        val label = remember(item) {
            val quantity = QuantityFormatter.format(item.quantity, item.unit, UnitSystem.METRIC, null, null)
            listOf(quantity, item.name).filter { it.isNotBlank() }.joinToString(" ")
        }
        CheckboxButton(
            checked = item.isChecked,
            onCheckedChange = { onToggle(item) },
            modifier = rowModifier(),
            transformation = rowSurface(),
            label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        )
    }
