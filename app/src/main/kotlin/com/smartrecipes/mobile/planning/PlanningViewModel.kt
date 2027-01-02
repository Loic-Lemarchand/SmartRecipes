package com.smartrecipes.mobile.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMessages
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.detail.AiResultsCache
import com.smartrecipes.mobile.household.SharedRecipeCache
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.ai.WeekNutrition
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.suggestion.PlannedDish
import com.smartrecipes.shared.domain.suggestion.WeekPlanner
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val proposed: Int = 0,
    /** Ces repas ont été choisis par l'IA. */
    val proposedByAi: Boolean = false,
    /** L'IA choisit les repas. */
    val proposing: Boolean = false
) {
    val mealCount: Int get() = days.sumOf { day -> day.meals.count { it.recipe != null } }
}

/**
 * Planning de la semaine : des recettes par jour, avec le nombre de personnes, puis « Créer la
 * liste de courses » qui fusionne leurs ingrédients (quantités cumulées). Ensuite la liste suit le
 * planning (2026-12-07) : un repas ajouté ou retiré, des portions changées, et seule la différence
 * est appliquée ([PlanShoppingUpdater]) ; ce qui est coché ou saisi à la main n'est pas touché.
 */
@HiltViewModel
class PlanningViewModel @Inject constructor(
    private val observeLibrary: ObserveLibrary,
    private val store: WeekPlanStore,
    private val shopping: PlanShoppingUpdater,
    private val nutritionCache: AiResultsCache,
    private val recipeAi: RecipeAi,
    private val preferences: PreferencesRepository,
    private val userStates: UserStateRepository,
    private val sharedRecipes: SharedRecipeCache,
    private val weekIdeas: WeekIdeas,
    aiMode: AiMode
) : ViewModel() {

    /** Jours du planning avant la dernière proposition (« Annuler »). */
    private var beforeProposal: Map<String, List<PlannedMeal>>? = null

    private val monday = MutableStateFlow(WeekPlan.mondayOf(LocalDate.now()))
    private val ui = MutableStateFlow(PlanningUiState())

    init {
        // Repas prévus par la famille avec une recette qui n'est pas dans ma bibliothèque (S28).
        viewModelScope.launch {
            combine(store.plan, observeLibrary()) { plan, library ->
                val mine = library.mapTo(HashSet()) { it.id.toString() }
                plan.days.values.flatten().map { it.recipeId }.filter { it !in mine }.toSet()
            }.collect { missing -> if (missing.isNotEmpty()) sharedRecipes.ensure(missing) }
        }
        viewModelScope.launch {
            shopping.updated.collect { ui.update { it.copy(message = UiText.of(R.string.planning_list_updated)) } }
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
        shopping.changed(day)
    }

    fun remove(day: LocalDate, mealId: String) {
        store.update { it.remove(day, mealId) }
        shopping.changed(day)
    }

    fun setServings(day: LocalDate, mealId: String, servings: Int) {
        store.update { it.setServings(day, mealId, servings) }
        shopping.changed(day)
    }

    fun consumeMessage() = ui.update { it.copy(message = null) }

    /**
     * « Proposer la semaine » : les jours vides (à partir d'aujourd'hui) reçoivent un plat de la
     * bibliothèque, choisi par l'IA ([WeekIdeas]) puis vérifié par les règles ([WeekPlanner]), pour
     * le nombre de personnes du foyer. Annulable.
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
        if (ui.value.proposing) return
        ui.update { it.copy(proposing = true) }
        viewModelScope.launch {
            try {
                propose(week, today, empty)
            } finally {
                ui.update { it.copy(proposing = false) }
            }
        }
    }

    private suspend fun propose(week: LocalDate, today: LocalDate, empty: List<LocalDate>) {
        val now = Instant.now()
        val plan = store.plan.value
        val prefs = preferences.observePreferences().first()
        val library = observeLibrary().first()
        val states = userStates.observeAll().first()
        // Les repas de la veille du lundi au lendemain du dimanche comptent pour varier.
        val planned = (-1L..7L).map(week::plusDays).flatMap { day ->
            plan.meals(day).map { PlannedDish(day, titleOf(it, library)) }
        }
        val titles = planned.map { it.title }
        val candidates = WeekPlanner.candidates(
            library = library,
            states = states,
            fridge = prefs.fridgeItems,
            household = prefs.dietFlags,
            emptyDays = empty,
            now = now,
            today = today,
            planned = titles
        )
        val chosen = weekIdeas.pick(candidates, library, states, empty, planned, prefs.fridgeItems, now, today)
        val all = WeekPlanner.propose(
            library = library,
            states = states,
            fridge = prefs.fridgeItems,
            household = prefs.dietFlags,
            emptyDays = empty,
            previousDay = { day ->
                plan.meals(day.minusDays(1)).firstOrNull()?.recipeId
                    ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            },
            now = now,
            today = today,
            chosen = chosen,
            planned = titles
        )
        // Un repas ajouté à la main pendant la réponse de l'IA garde son jour.
        val proposal = all.filterKeys { store.plan.value.meals(it).isEmpty() }
        if (proposal.isEmpty()) {
            ui.update { it.copy(message = UiText.of(R.string.planning_propose_none)) }
            return
        }
        beforeProposal = store.plan.value.days
        store.update { current ->
            proposal.entries.fold(current) { acc, (day, recipe) ->
                acc.add(day, recipe, servings = prefs.defaultServings.takeIf { it > 0 })
            }
        }
        ui.update { it.copy(proposed = proposal.size, proposedByAi = chosen.isNotEmpty()) }
        shopping.changed(week)
    }

    private fun titleOf(meal: PlannedMeal, library: List<Recipe>): String =
        meal.title.ifBlank { library.firstOrNull { it.id.toString() == meal.recipeId }?.title.orEmpty() }

    /** Annule la dernière proposition (les repas ajoutés à la main depuis sont gardés). */
    fun undoProposal() {
        val before = beforeProposal ?: return
        beforeProposal = null
        store.update { it.copy(days = before) }
        ui.update { it.copy(proposed = 0) }
        shopping.changed(monday.value)
    }

    fun consumeProposed() = ui.update { it.copy(proposed = 0) }

    fun consumeCreated() = ui.update { it.copy(listCreated = false) }

    /** « Créer la liste de courses » (ou l'ouvrir, à jour, si elle suit déjà le planning). */
    fun createShoppingList() {
        val s = state.value
        if (s.mealCount == 0 || s.creating) return
        ui.update { it.copy(creating = true) }
        viewModelScope.launch {
            val ok = shopping.sync(s.monday)
            ui.update {
                if (ok) {
                    it.copy(creating = false, listCreated = true)
                } else {
                    it.copy(creating = false, message = UiText.of(R.string.error_sign_in_again))
                }
            }
        }
    }
}
