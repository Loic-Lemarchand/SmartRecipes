package com.smartrecipes.mobile.shopping

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.AddManualShoppingItem
import com.smartrecipes.shared.domain.usecase.shopping.AddRecipesToShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.DeleteShoppingItems
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.ObserveShoppingItems
import com.smartrecipes.shared.domain.usecase.shopping.TidyResult
import com.smartrecipes.shared.domain.usecase.shopping.TidyShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.ToggleShoppingItemChecked
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Libellé d'un rayon, dans l'ordre d'un parcours de magasin (enum [Aisle]). */
val Aisle.label: String
    get() = when (this) {
        Aisle.PRODUCE -> "Fruits et légumes"
        Aisle.MEAT_FISH -> "Boucherie, poissonnerie"
        Aisle.DAIRY -> "Crèmerie"
        Aisle.BAKERY -> "Boulangerie"
        Aisle.GROCERY -> "Épicerie"
        Aisle.SPICES -> "Épices et condiments"
        Aisle.FROZEN -> "Surgelés"
        Aisle.DRINKS -> "Boissons"
        Aisle.HOUSEHOLD -> "Maison"
        Aisle.OTHER -> "Autres"
    }

data class AisleSection(val aisle: Aisle, val items: List<ShoppingItem>)

/** Articles à acheter groupés par rayon (ordre de l'enum), puis articles cochés à part. */
internal fun groupByAisle(items: List<ShoppingItem>): Pair<List<AisleSection>, List<ShoppingItem>> {
    val (checked, toBuy) = items.partition { it.isChecked }
    val sections = toBuy
        .groupBy { it.aisle }
        .toSortedMap(compareBy { it.ordinal })
        .map { (aisle, list) -> AisleSection(aisle, list.sortedBy { it.name.lowercase() }) }
    return sections to checked.sortedBy { it.name.lowercase() }
}

data class ShoppingUiState(
    val list: ShoppingList? = null,
    val sections: List<AisleSection> = emptyList(),
    val checked: List<ShoppingItem> = emptyList(),
    val library: List<Recipe> = emptyList(),
    val loading: Boolean = true,
    val message: String? = null,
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
    observeItems: ObserveShoppingItems,
    observeLibrary: ObserveLibrary,
    private val addRecipes: AddRecipesToShoppingList,
    private val addManualItem: AddManualShoppingItem,
    private val toggleChecked: ToggleShoppingItemChecked,
    private val deleteItems: DeleteShoppingItems,
    private val tidyShoppingList: TidyShoppingList
) : ViewModel() {

    private val list = MutableStateFlow<ShoppingList?>(null)
    private val message = MutableStateFlow<String?>(null)
    private val tidying = MutableStateFlow(false)

    init {
        viewModelScope.launch { list.value = ensureShoppingList() }
    }

    val state: StateFlow<ShoppingUiState> = combine(
        list.filterNotNull().flatMapLatest { current ->
            observeItems(current.id).map { current to it }
        },
        observeLibrary(),
        message,
        tidying
    ) { (current, items), recipes, msg, busy ->
        val (sections, checked) = groupByAisle(items)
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

    fun delete(item: ShoppingItem) {
        viewModelScope.launch { deleteItems(listOf(item.id)) }
    }

    fun clearChecked() {
        val ids = state.value.checked.map { it.id }
        viewModelScope.launch { deleteItems(ids) }
    }

    /** Ajoute les ingrédients des recettes choisies, à leur nombre de portions. */
    fun addRecipes(ids: Set<RecipeId>) {
        val current = list.value ?: return
        val selections = state.value.library
            .filter { it.id in ids }
            .map { RecipeSelection(it, it.servings ?: 1) }
        viewModelScope.launch {
            val count = addRecipes(current, selections)
            if (count == 0) {
                message.value = "Ces recettes n’ont pas d’ingrédients."
                return@launch
            }
            // La liste est déjà remplie (fusion locale) ; l'IA la range ensuite.
            val tidied = tidy(current)
            message.value = addedMessage(count, tidied)
        }
    }

    /** Bouton « Ranger avec l'IA » : doublons regroupés, noms nettoyés, rayons. */
    fun tidyNow() {
        val current = list.value ?: return
        if (tidying.value) return
        viewModelScope.launch {
            message.value = when (val result = tidy(current)) {
                null -> "Rangement indisponible pour le moment : la liste reste telle quelle."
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
        private fun duplicates(n: Int) = if (n == 1) "1 doublon regroupé" else "$n doublons regroupés"

        fun tidiedMessage(result: TidyResult): String = when {
            result.merged > 0 -> "Liste rangée : ${duplicates(result.merged)}."
            result.updated > 0 -> "Liste rangée : noms et rayons corrigés."
            else -> "La liste est déjà rangée."
        }

        fun addedMessage(count: Int, tidied: TidyResult?): String {
            val added = if (count == 1) "1 article ajouté" else "$count articles ajoutés"
            return when {
                tidied == null -> "$added à la liste."
                tidied.merged > 0 -> "$added, ${duplicates(tidied.merged)} par l’IA."
                else -> "$added et rangés par l’IA."
            }
        }
    }
}
