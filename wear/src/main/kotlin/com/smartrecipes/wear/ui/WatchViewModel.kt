package com.smartrecipes.wear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.wear.cooking.WatchKitchen
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Recette en cours sur un autre appareil, connue par Supabase (design §12.3, EX-76). */
data class ResumeCandidate(val recipe: Recipe, val step: Int, val servings: Int?)

/** Tout ce que la montre affiche, lu dans Room (rempli par la synchronisation de la montre). */
data class WatchLibrary(
    val loaded: Boolean = false,
    val recipes: List<Recipe> = emptyList(),
    val states: Map<RecipeId, UserRecipeState> = emptyMap(),
    val resume: ResumeCandidate? = null
) {
    val favorites: List<Recipe> get() = recipes.filter { states[it.id]?.isFavorite == true }

    /** Réalisées récemment, la plus récente d'abord. */
    val recent: List<Recipe>
        get() = recipes.filter { states[it.id]?.lastCookedAt != null }
            .sortedByDescending { states[it.id]?.lastCookedAt }

    fun recipe(id: String): Recipe? = recipes.firstOrNull { it.id.toString() == id }

    /** Nombre affiché sous une entrée ; rien tant que Room n'a pas répondu (évite un « 0 » trompeur). */
    fun count(list: List<Recipe>): String? = if (loaded) "${list.size}" else null
}

@HiltViewModel
class WatchViewModel @Inject constructor(
    private val recipes: RecipeRepository,
    private val userState: UserStateRepository,
    private val shopping: ShoppingRepository,
    val kitchen: WatchKitchen
) : ViewModel() {

    val kitchenState: StateFlow<KitchenState> = kitchen.state

    val library: StateFlow<WatchLibrary> = combine(
        recipes.observeAll(),
        userState.observeAll(),
        kitchen.state.map { it.session?.recipeId }
    ) { all, states, cookingHere ->
        val byRecipe = states.associateBy { it.recipeId }
        val sorted = all.sortedBy { it.title.lowercase() }
        WatchLibrary(
            loaded = true,
            recipes = sorted,
            states = byRecipe,
            resume = if (cookingHere != null) null else resumeCandidate(sorted, states)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), WatchLibrary())

    /** Liste de courses en cours : la plus récemment modifiée ; cochés en bas (EX-77). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shoppingItems: StateFlow<List<ShoppingItem>?> = shopping.observeLists()
        .map { lists -> lists.maxByOrNull { it.updatedAt }?.id }
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else shopping.observeItems(id) }
        .map { items -> items.sortedWith(compareBy<ShoppingItem>({ it.isChecked }, { it.aisle.ordinal }, { it.name })) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    fun startCooking(recipe: Recipe, step: Int = 0, servings: Int? = recipe.servings) {
        kitchen.start(recipe, step, servings)
    }

    fun toggleFavorite(recipe: Recipe) = write("watch_favorite_failed") {
        userState.setFavorite(recipe.id, library.value.states[recipe.id]?.isFavorite != true)
    }

    fun toggleIngredient(recipe: Recipe, ingredientId: java.util.UUID) = write("watch_ingredient_failed") {
        val checked = library.value.states[recipe.id]?.checkedIngredientIds.orEmpty()
        val next = if (ingredientId in checked) checked - ingredientId else checked + ingredientId
        userState.setCheckedIngredients(recipe.id, next)
    }

    fun toggleShoppingItem(item: ShoppingItem) = write("watch_shopping_failed") {
        shopping.setChecked(item.id, !item.isChecked)
    }

    private fun write(code: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { AppLogger.warn("$code type=${it::class.simpleName}") }
        }
    }

    companion object {
        private const val STOP_MS = 5_000L
        private val RESUME_WINDOW: Duration = Duration.ofHours(12)

        /** Cuisine active mise à jour il y a moins de 12 h (Ex. 35.10), la plus récente. */
        fun resumeCandidate(
            recipes: List<Recipe>,
            states: List<UserRecipeState>,
            now: Instant = Instant.now()
        ): ResumeCandidate? {
            val state = states
                .filter { it.cookingActive && Duration.between(it.updatedAt, now) < RESUME_WINDOW }
                .maxByOrNull { it.updatedAt } ?: return null
            val recipe = recipes.firstOrNull { it.id == state.recipeId && it.steps.isNotEmpty() } ?: return null
            return ResumeCandidate(
                recipe,
                (state.cookingStep ?: 0).coerceIn(0, recipe.steps.lastIndex),
                state.cookingServings
            )
        }
    }
}
