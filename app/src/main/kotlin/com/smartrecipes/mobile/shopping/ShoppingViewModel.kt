package com.smartrecipes.mobile.shopping

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.fridge.PantryPrefs
import com.smartrecipes.mobile.fridge.withFridgeNote
import com.smartrecipes.mobile.pricing.Prices
import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.pricing.CostEstimate
import com.smartrecipes.shared.domain.pricing.LineCost
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.AddManualShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.AddRecipesToShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.DeleteShoppingItems
import com.smartrecipes.shared.domain.usecase.shopping.EditShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.ObserveShoppingItems
import com.smartrecipes.shared.domain.usecase.shopping.ObserveShoppingLists
import com.smartrecipes.shared.domain.usecase.shopping.TidyResult
import com.smartrecipes.shared.domain.usecase.shopping.TidyShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.ToggleShoppingItemChecked
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Libellé d'un rayon, dans l'ordre d'un parcours de magasin (enum [Aisle]). */
@get:StringRes
val Aisle.label: Int
    get() = when (this) {
        Aisle.PRODUCE -> R.string.aisle_produce
        Aisle.MEAT_FISH -> R.string.aisle_meat_fish
        Aisle.DAIRY -> R.string.aisle_dairy
        Aisle.BAKERY -> R.string.aisle_bakery
        Aisle.GROCERY -> R.string.aisle_grocery
        Aisle.SPICES -> R.string.aisle_spices
        Aisle.FROZEN -> R.string.aisle_frozen
        Aisle.DRINKS -> R.string.aisle_drinks
        Aisle.HOUSEHOLD -> R.string.aisle_household
        Aisle.OTHER -> R.string.aisle_other
    }

data class AisleSection(val aisle: Aisle, val items: List<ShoppingItem>)

/**
 * Articles à acheter groupés par rayon, dans l'ordre de [order] (le parcours de « mon magasin »,
 * l'ordre de l'enum par défaut), puis articles cochés à part.
 */
internal fun groupByAisle(
    items: List<ShoppingItem>,
    order: List<Aisle> = Aisle.entries
): Pair<List<AisleSection>, List<ShoppingItem>> {
    val (checked, toBuy) = items.partition { it.isChecked }
    val rank = AisleOrder.complete(order).withIndex().associate { (index, aisle) -> aisle to index }
    val sections = toBuy
        .groupBy { it.aisle }
        .toSortedMap(compareBy { rank.getValue(it) })
        .map { (aisle, list) -> AisleSection(aisle, list.sortedBy { it.name.lowercase() }) }
    return sections to checked.sortedBy { it.name.lowercase() }
}

data class ShoppingUiState(
    val list: ShoppingList? = null,
    val sections: List<AisleSection> = emptyList(),
    val checked: List<ShoppingItem> = emptyList(),
    val library: List<Recipe> = emptyList(),
    val loading: Boolean = true,
    val message: UiText? = null,
    /** Rangement par l'IA en cours (doublons, noms, rayons). */
    val tidying: Boolean = false
) {
    val toBuyCount: Int get() = sections.sumOf { it.items.size }
    val isEmpty: Boolean get() = !loading && sections.isEmpty() && checked.isEmpty()
}

/** Liste de courses (design §11.6) : une liste par défaut, articles par rayon. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ShoppingViewModel @Inject constructor(
    ensureShoppingList: EnsureShoppingList,
    observeLists: ObserveShoppingLists,
    observeItems: ObserveShoppingItems,
    observeLibrary: ObserveLibrary,
    private val addRecipes: AddRecipesToShoppingList,
    private val addManualItem: AddManualShoppingItem,
    private val editItem: EditShoppingItem,
    private val toggleChecked: ToggleShoppingItemChecked,
    private val deleteItems: DeleteShoppingItems,
    private val tidyShoppingList: TidyShoppingList,
    private val aisleOrder: AisleOrder,
    private val pantry: PantryPrefs,
    private val prices: Prices
) : ViewModel() {

    /** Prix saisis par l'utilisateur, pour l'estimation de la liste. */
    val userPrices: StateFlow<Map<String, Double>> = prices.userPrices

    /** « Mes prix par rapport à la moyenne », en pour cent. */
    val priceAdjust: StateFlow<Int> = prices.adjustPercent

    /** Coût estimé des articles à acheter (moyennes nationales). */
    fun estimate(items: List<ShoppingItem>, user: Map<String, Double>, adjust: Int): CostEstimate =
        prices.estimator(user, adjust).shopping(items)

    /** Prix estimé de chaque article à acheter, affiché sur la ligne (null : non estimé). */
    fun itemPrices(items: List<ShoppingItem>, user: Map<String, Double>, adjust: Int): Map<ShoppingItemId, Double> =
        prices.estimator(user, adjust).shoppingLines(items)
            .mapNotNull { (id, line) -> (line as? LineCost.Estimated)?.let { id to it.cost } }
            .toMap()

    /** Ordre des rayons de « mon magasin ». */
    val aisles: StateFlow<List<Aisle>> = aisleOrder.order

    fun moveAisle(aisle: Aisle, by: Int) = aisleOrder.set(AisleOrder.move(aisleOrder.order.value, aisle, by))

    fun resetAisles() = aisleOrder.reset()

    /**
     * LA liste (la plus ancienne), suivie en continu : la même que celle que remplit la fiche recette
     * (`EnsureShoppingList`). Avant le 2026-12-07, la liste était lue une fois à l'ouverture : créée
     * avant que le sync ne ramène l'ancienne, l'écran restait sur une liste que plus rien ne remplissait.
     */
    private val list: StateFlow<ShoppingList?> = observeLists()
        .map { it.firstOrNull() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val message = MutableStateFlow<UiText?>(null)
    private val tidying = MutableStateFlow(false)

    init {
        // Aucune liste : en créer une ; plusieurs (doublons) : les fusionner dans la plus ancienne.
        viewModelScope.launch {
            observeLists().map { it.size }.distinctUntilChanged().collect { count ->
                if (count != 1) ensureShoppingList()
            }
        }
    }

    val state: StateFlow<ShoppingUiState> = combine(
        list.filterNotNull().flatMapLatest { current ->
            observeItems(current.id).map { current to it }
        },
        observeLibrary(),
        message,
        tidying,
        aisleOrder.order
    ) { (current, items), recipes, msg, busy, order ->
        val (sections, checked) = groupByAisle(items, order)
        ShoppingUiState(
            list = current,
            sections = sections,
            checked = checked,
            library = recipes,
            loading = false,
            message = msg,
            tidying = busy
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShoppingUiState())

    fun toggle(item: ShoppingItem) {
        viewModelScope.launch { toggleChecked(item.id, !item.isChecked) }
    }

    fun addItem(name: String) {
        val current = list.value ?: return
        viewModelScope.launch { addManualItem(current, name) }
    }

    /** Appui long : nouvelle saisie de l'article (« 3 citrons », « 1 kg de farine »). */
    fun edit(item: ShoppingItem, text: String) {
        viewModelScope.launch {
            if (editItem(item, text) == null) message.value = UiText.of(R.string.shopping_edit_empty)
        }
    }

    fun delete(item: ShoppingItem) {
        viewModelScope.launch { deleteItems(listOf(item.id)) }
    }

    /** « Vider les cochés » : les achats sont rangés dans Mon frigo (réglage « Mon frigo dans les courses »). */
    fun clearChecked() {
        val checked = state.value.checked
        viewModelScope.launch {
            val stored = pantry.store(checked.map { it.name })
            deleteItems(checked.map { it.id })
            if (stored > 0) message.value = UiText.Plural(R.plurals.pantry_stored, stored)
        }
    }

    /**
     * « Vider la liste » (demande du 2026-12-08) : tous les articles partent d'un coup. Ceux qui sont
     * cochés (achetés) vont dans Mon frigo, comme avec « Retirer » ; les autres sont seulement retirés.
     */
    fun clearAll() {
        val current = state.value
        val all = current.sections.flatMap { it.items } + current.checked
        if (all.isEmpty()) return
        viewModelScope.launch {
            val stored = pantry.store(current.checked.map { it.name })
            deleteItems(all.map { it.id })
            message.value = if (stored > 0) {
                UiText.Plural(R.plurals.pantry_stored, stored)
            } else {
                UiText.of(R.string.shopping_cleared)
            }
        }
    }

    /** Ajoute les ingrédients des recettes choisies, à leur nombre de portions. */
    fun addRecipes(ids: Set<RecipeId>) {
        val current = list.value ?: return
        val selections = state.value.library
            .filter { it.id in ids }
            .map { RecipeSelection(it, it.servings ?: 1) }
        viewModelScope.launch {
            val skipped = pantry.skipped(selections)
            val count = addRecipes(current, selections, skipped)
            if (count == 0) {
                message.value = withFridgeNote(UiText.of(R.string.shopping_no_ingredients), skipped.size)
                return@launch
            }
            // La liste est déjà remplie (fusion locale) ; l'IA la range ensuite.
            val tidied = tidy(current)
            message.value = withFridgeNote(addedMessage(count, tidied), skipped.size)
        }
    }

    /** Bouton « Ranger avec l'IA » : doublons regroupés, noms nettoyés, rayons. */
    fun tidyNow() {
        val current = list.value ?: return
        if (tidying.value) return
        viewModelScope.launch {
            message.value = when (val result = tidy(current)) {
                null -> UiText.of(R.string.shopping_tidy_unavailable)
                else -> tidiedMessage(result)
            }
        }
    }

    private suspend fun tidy(current: ShoppingList): TidyResult? {
        tidying.value = true
        return try {
            tidyShoppingList(current)
        } finally {
            tidying.value = false
        }
    }

    fun consumeMessage() = message.update { null }

    companion object {
        private fun duplicates(n: Int) = UiText.Plural(R.plurals.shopping_duplicates, n)

        fun tidiedMessage(result: TidyResult): UiText = when {
            result.merged > 0 -> UiText.of(R.string.shopping_tidied_merged, duplicates(result.merged))
            result.updated > 0 -> UiText.of(R.string.shopping_tidied_updated)
            else -> UiText.of(R.string.shopping_already_tidy)
        }

        fun addedMessage(count: Int, tidied: TidyResult?): UiText {
            val added = UiText.Plural(R.plurals.shopping_added, count)
            return when {
                tidied == null -> UiText.of(R.string.shopping_added_to_list, added)
                tidied.merged > 0 -> UiText.of(R.string.shopping_added_merged, added, duplicates(tidied.merged))
                else -> UiText.of(R.string.shopping_added_tidied, added)
            }
        }
    }
}
