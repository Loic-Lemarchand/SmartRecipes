package com.smartrecipes.mobile.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.detail.AiResultsCache
import com.smartrecipes.mobile.fridge.PantryPrefs
import com.smartrecipes.mobile.household.SharedRecipeCache
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.WeekNutrition
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.suggestion.WeekPlanner
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.SyncPlanShopping
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Un repas affiché : la recette (null si elle a été supprimée) et le nombre de personnes. */
data class MealUi(
    val meal: PlannedMeal,
    val recipe: Recipe?,
    /** Recette d'un autre membre de la famille (lue en ligne, S28). */
    val shared: Boolean = false
)

data class DayUi(val date: LocalDate, val meals: List<MealUi>)

data class PlanningUiState(
    val monday: LocalDate = WeekPlan.mondayOf(LocalDate.now()),
    val days: List<DayUi> = emptyList(),
    val library: List<Recipe> = emptyList(),
    val creating: Boolean = false,
    val message: com.smartrecipes.shared.i18n.UiText? = null,
    /** Liste de courses créée : l'écran revient aux courses. */
    val listCreated: Boolean = false,
    /** La liste de courses de cette semaine existe et suit le planning. */
    val followsShopping: Boolean = false,
    /** Repas ajoutés par « Proposer la semaine » (message avec « Annuler »). */
    val proposed: Int = 0
) {
    val mealCount: Int get() = days.sumOf { day -> day.meals.count { it.recipe != null } }
}

/**
 * Planning de la semaine : des recettes par jour, avec le nombre de personnes, puis « Créer la
 * liste de courses » qui fusionne leurs ingrédients (quantités cumulées). Ensuite la liste suit le
 * planning (2026-12-07) : un repas ajouté ou retiré, des portions changées, et seule la différence
 * est appliquée ([SyncPlanShopping]) ; ce qui est coché ou saisi à la main n'est pas touché.
 */
@HiltViewModel
class PlanningViewModel @Inject constructor(
    private val observeLibrary: ObserveLibrary,
    private val store: WeekPlanStore,
    private val ensureShoppingList: EnsureShoppingList,
    private val syncPlanShopping: SyncPlanShopping,
    private val nutritionCache: AiResultsCache,
    private val recipeAi: RecipeAi,
    private val pantry: PantryPrefs,
    private val preferences: PreferencesRepository,
    private val userStates: UserStateRepository,
    private val sharedRecipes: SharedRecipeCache,
    aiMode: AiMode
) : ViewModel() {

    /** Jours du planning avant la dernière proposition (« Annuler »). */
    private var beforeProposal: Map<String, List<PlannedMeal>>? = null

    private val monday = MutableStateFlow(WeekPlan.mondayOf(LocalDate.now()))
    private val ui = MutableStateFlow(PlanningUiState())
    private val syncing = Mutex()
    private var pendingSync: Job? = null

    init {
        // Repas prévus par la famille avec une recette qui n'est pas dans ma bibliothèque (S28).
        viewModelScope.launch {
            combine(store.plan, observeLibrary()) { plan, library ->
                val mine = library.mapTo(HashSet()) { it.id.toString() }
                plan.days.values.flatten().map { it.recipeId }.filter { it !in mine }.toSet()
            }.collect { missing -> if (missing.isNotEmpty()) sharedRecipes.ensure(missing) }
        }
    }

    val state: StateFlow<PlanningUiState> =
        combine(observeLibrary(), store.plan, monday, ui, sharedRecipes.recipes) { library, plan, week, base, shared ->
            val byId = library.associateBy { it.id.toString() }
            base.copy(
                monday = week,
                library = library,
                days = WeekPlan.weekDays(week).map { day ->
                    DayUi(
                        day,
                        plan.meals(day).map { meal ->
                            val own = byId[meal.recipeId]
                            MealUi(meal, own ?: shared[meal.recipeId], shared = own == null && meal.recipeId in shared)
                        }
                    )
                },
                followsShopping = plan.followsShopping(week)
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanningUiState())

    private val estimating = MutableStateFlow(false)

    /** « Nutrition de la semaine » : estimations connues des repas prévus, par personne. */
    val nutrition: StateFlow<WeekNutritionUi> =
        combine(state, nutritionCache.version, aiMode.heavyAiTask, estimating) { s, _, heavy, busy ->
            val recipes = plannedRecipes(s)
            WeekNutritionUi(
                nutrition = WeekNutrition.of(recipes.map(nutritionCache::nutrition)),
                missing = recipes.distinctBy { it.id }.count { nutritionCache.nutrition(it) == null },
                estimating = busy,
                heavyAi = heavy
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WeekNutritionUi())

    /** Estime par l'IA la nutrition des recettes prévues qui ne l'ont pas encore (une à une). */
    fun estimateNutrition() {
        if (estimating.value) return
        val todo = plannedRecipes(state.value)
            .distinctBy { it.id }
            .filter { nutritionCache.nutrition(it) == null }
        if (todo.isEmpty()) return
        estimating.value = true
        viewModelScope.launch {
            try {
                for (recipe in todo) {
                    val estimate = try {
                        recipeAi.nutrition(recipe)
                    } catch (e: ImportException) {
                        ui.update { it.copy(message = AiMessages.of(e.importError)) }
                        break
                    }
                    nutritionCache.put(recipe, estimate)
                }
            } finally {
                estimating.value = false
            }
        }
    }

    private fun plannedRecipes(s: PlanningUiState): List<Recipe> =
        s.days.flatMap { day -> day.meals.mapNotNull { it.recipe } }

    fun previousWeek() = monday.update { it.minusWeeks(1) }

    fun nextWeek() = monday.update { it.plusWeeks(1) }

    fun thisWeek() {
        monday.value = WeekPlan.mondayOf(LocalDate.now())
    }

    fun add(day: LocalDate, recipes: List<Recipe>) {
        store.update { plan -> recipes.fold(plan) { acc, recipe -> acc.add(day, recipe) } }
        planChanged(day)
    }

    fun remove(day: LocalDate, mealId: String) {
        store.update { it.remove(day, mealId) }
        planChanged(day)
    }

    fun setServings(day: LocalDate, mealId: String, servings: Int) {
        store.update { it.setServings(day, mealId, servings) }
        planChanged(day)
    }

    fun consumeMessage() = ui.update { it.copy(message = null) }

    /**
     * « Proposer la semaine » : les jours vides (à partir d'aujourd'hui) reçoivent un plat de la
     * bibliothèque ([WeekPlanner]), pour le nombre de personnes du foyer. Annulable.
     */
    fun proposeWeek() {
        val week = monday.value
        val today = LocalDate.now()
        val plan = store.plan.value
        val empty = WeekPlan.weekDays(week).filter { !it.isBefore(today) && plan.meals(it).isEmpty() }
        if (empty.isEmpty()) {
            ui.update { it.copy(message = UiText.of(R.string.planning_week_full)) }
            return
        }
        viewModelScope.launch {
            val prefs = preferences.observePreferences().first()
            val proposal = WeekPlanner.propose(
                library = observeLibrary().first(),
                states = userStates.observeAll().first(),
                fridge = prefs.fridgeItems,
                household = prefs.dietFlags,
                emptyDays = empty,
                previousDay = { day ->
                    plan.meals(day.minusDays(1)).firstOrNull()?.recipeId
                        ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                },
                now = Instant.now(),
                today = today
            )
            if (proposal.isEmpty()) {
                ui.update { it.copy(message = UiText.of(R.string.planning_propose_none)) }
                return@launch
            }
            beforeProposal = store.plan.value.days
            store.update { current ->
                proposal.entries.fold(current) { acc, (day, recipe) ->
                    acc.add(day, recipe, servings = prefs.defaultServings.takeIf { it > 0 })
                }
            }
            ui.update { it.copy(proposed = proposal.size) }
            planChanged(week)
        }
    }

    /** Annule la dernière proposition (les repas ajoutés à la main depuis sont gardés). */
    fun undoProposal() {
        val before = beforeProposal ?: return
        beforeProposal = null
        store.update { it.copy(days = before) }
        ui.update { it.copy(proposed = 0) }
        planChanged(monday.value)
    }

    fun consumeProposed() = ui.update { it.copy(proposed = 0) }

    fun consumeCreated() = ui.update { it.copy(listCreated = false) }

    /** « Créer la liste de courses » (ou l'ouvrir, à jour, si elle suit déjà le planning). */
    fun createShoppingList() {
        val s = state.value
        if (s.mealCount == 0 || s.creating) return
        pendingSync?.cancel()
        ui.update { it.copy(creating = true) }
        viewModelScope.launch {
            val ok = sync(s.monday)
            ui.update {
                if (ok) {
                    it.copy(creating = false, listCreated = true)
                } else {
                    it.copy(creating = false, message = UiText.of(R.string.error_sign_in_again))
                }
            }
        }
    }

    /** Liste qui suit le planning : mise à jour peu après le dernier changement (+/- répétés). */
    private fun planChanged(day: LocalDate) {
        val week = WeekPlan.mondayOf(day)
        if (!store.plan.value.followsShopping(week)) return
        pendingSync?.cancel()
        pendingSync = viewModelScope.launch {
            delay(SYNC_DELAY_MS)
            if (sync(week)) ui.update { it.copy(message = UiText.of(R.string.planning_list_updated)) }
        }
    }

    /** Applique à la liste la différence avec ce que le planning de [week] y avait mis. */
    private suspend fun sync(week: LocalDate): Boolean = syncing.withLock {
        val list = ensureShoppingList() ?: return@withLock false
        val plan = store.plan.value
        val selections = plan.selections(week, observeLibrary().first() + sharedRecipes.recipes.value.values)
        val contribution = syncPlanShopping(
            list,
            plan.contribution(week, list.id),
            selections,
            pantry.skipped(selections)
        )
        store.update { it.withShopping(week, list.id, contribution) }
        true
    }

    private companion object {
        const val SYNC_DELAY_MS = 800L
    }
}
