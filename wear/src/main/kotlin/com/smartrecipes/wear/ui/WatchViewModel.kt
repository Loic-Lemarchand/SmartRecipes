package com.smartrecipes.wear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.repository.CollectionRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.wear.cooking.WatchKitchen
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Recette en cours sur un autre appareil, connue par Supabase (design §12.3, EX-76). */
data class ResumeCandidate(val recipe: Recipe, val step: Int, val servings: Int?)

/** Collection et ses recettes, prêtes à afficher. */
data class WatchCollection(val id: String, val title: String, val recipes: List<Recipe>)

/**
 * Tout ce que la montre affiche, lu dans Room (rempli par la synchronisation de la montre). Listes
 * calculées une seule fois, hors du thread principal ([of]) : l'affichage n'a rien à trier.
 */
data class WatchLibrary(
    val loaded: Boolean = false,
    val recipes: List<Recipe> = emptyList(),
    val states: Map<RecipeId, UserRecipeState> = emptyMap(),
    val resume: ResumeCandidate? = null,
    val favorites: List<Recipe> = emptyList(),
    /** Réalisées récemment, la plus récente d'abord. */
    val recent: List<Recipe> = emptyList(),
    val collections: List<WatchCollection> = emptyList()
) {
    private val byId: Map<String, Recipe> = recipes.associateBy { it.id.toString() }

    /** Texte cherché de chaque recette (titre, étiquettes, ingrédients), préparé à la première recherche. */
    private val searchable: List<Pair<Recipe, String>> by lazy {
        recipes.map { recipe ->
            recipe to plain((listOf(recipe.title) + recipe.tags + recipe.ingredients.map { it.name }).joinToString(" "))
        }
    }

    fun recipe(id: String): Recipe? = byId[id]

    /** Nombre affiché sous une entrée ; rien tant que Room n'a pas répondu (évite un « 0 » trompeur). */
    fun count(list: List<Recipe>): String? = if (loaded) "${list.size}" else null

    /** Recettes contenant tous les mots, sans tenir compte des accents ; celles au titre voulu d'abord. */
    fun search(query: String): List<Recipe> {
        val words = plain(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return recipes
        return searchable.filter { (_, text) -> words.all { it in text } }
            .map { it.first }
            .sortedByDescending { recipe -> words.all { it in plain(recipe.title) } }
    }

    companion object {
        private val MARKS = Regex("\\p{M}+")

        private fun plain(text: String): String =
            Normalizer.normalize(text.lowercase().replace("œ", "oe"), Normalizer.Form.NFD).replace(MARKS, "")

        fun of(
            all: List<Recipe>,
            states: List<UserRecipeState>,
            collections: List<RecipeCollection>,
            memberships: Map<CollectionId, List<RecipeId>>,
            cookingHere: Boolean
        ): WatchLibrary {
            val byRecipe = states.associateBy { it.recipeId }
            val sorted = all.sortedBy { plain(it.title) }
            return WatchLibrary(
                loaded = true,
                recipes = sorted,
                states = byRecipe,
                resume = if (cookingHere) null else WatchViewModel.resumeCandidate(sorted, states),
                favorites = sorted.filter { byRecipe[it.id]?.isFavorite == true },
                recent = sorted.filter { byRecipe[it.id]?.lastCookedAt != null }
                    .sortedByDescending { byRecipe[it.id]?.lastCookedAt },
                collections = collections.sortedBy { it.position }.map { collection ->
                    val ids = memberships[collection.id].orEmpty().toSet()
                    WatchCollection(
                        id = collection.id.toString(),
                        title = listOfNotNull(collection.emoji, collection.name).joinToString(" "),
                        recipes = sorted.filter { it.id in ids }
                    )
                }
            )
        }
    }
}

@HiltViewModel
class WatchViewModel @Inject constructor(
    private val recipes: RecipeRepository,
    private val userState: UserStateRepository,
    private val shopping: ShoppingRepository,
    collections: CollectionRepository,
    val kitchen: WatchKitchen
) : ViewModel() {

    val kitchenState: StateFlow<KitchenState> = kitchen.state

    val library: StateFlow<WatchLibrary> = combine(
        recipes.observeAll(),
        userState.observeAll(),
        collections.observeAll(),
        collections.observeMemberships(),
        kitchen.state.map { it.session != null }.distinctUntilChanged()
    ) { all, states, allCollections, memberships, cookingHere ->
        WatchLibrary.of(all, states, allCollections, memberships, cookingHere)
    }
        // Premier sync : les tables arrivent par lots, seul le dernier état compte.
        .conflate()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), WatchLibrary())

    /** Liste de courses en cours : la plus récemment modifiée (EX-77). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shoppingItems: StateFlow<List<ShoppingItem>?> = shopping.observeLists()
        .map { lists -> lists.maxByOrNull { it.updatedAt }?.id }
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else shopping.observeItems(id) }
        .map { items -> items.sortedBy { it.name.lowercase() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    fun startCooking(recipe: Recipe, step: Int, servings: Int?) {
        kitchen.start(recipe, step, servings)
    }

    /** « Cuisiner » depuis la fiche : reprend la recette déjà en cours, à l'étape [step] si elle est donnée. */
    fun cook(recipe: Recipe, cookingThis: Boolean, step: Int?, servings: Int?) {
        if (!cookingThis) {
            kitchen.start(recipe, step ?: 0, servings)
        } else {
            step?.let(kitchen::goTo)
        }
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
