package com.smartrecipes.mobile.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.AddRecipesToShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.TidyShoppingList
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Un repas affiché : la recette (null si elle a été supprimée) et le nombre de personnes. */
data class MealUi(val meal: PlannedMeal, val recipe: Recipe?)

data class DayUi(val date: LocalDate, val meals: List<MealUi>)

data class PlanningUiState(
    val monday: LocalDate = WeekPlan.mondayOf(LocalDate.now()),
    val days: List<DayUi> = emptyList(),
    val library: List<Recipe> = emptyList(),
    val creating: Boolean = false,
    val message: com.smartrecipes.shared.i18n.UiText? = null,
    /** Liste de courses créée : l'écran revient aux courses. */
    val listCreated: Boolean = false
) {
    val mealCount: Int get() = days.sumOf { day -> day.meals.count { it.recipe != null } }
}

/**
 * Planning de la semaine : des recettes par jour, avec le nombre de personnes, puis « Créer la
 * liste de courses » qui fusionne leurs ingrédients (quantités cumulées) et range la liste avec
 * l'IA si elle est disponible.
 */
@HiltViewModel
class PlanningViewModel @Inject constructor(
    observeLibrary: ObserveLibrary,
    private val store: WeekPlanStore,
    private val ensureShoppingList: EnsureShoppingList,
    private val addRecipes: AddRecipesToShoppingList,
    private val tidyShoppingList: TidyShoppingList
) : ViewModel() {

    private val monday = MutableStateFlow(WeekPlan.mondayOf(LocalDate.now()))
    private val ui = MutableStateFlow(PlanningUiState())

    val state: StateFlow<PlanningUiState> =
        combine(observeLibrary(), store.plan, monday, ui) { library, plan, week, base ->
            val byId = library.associateBy { it.id.toString() }
            base.copy(
                monday = week,
                library = library,
                days = WeekPlan.weekDays(week).map { day ->
                    DayUi(day, plan.meals(day).map { MealUi(it, byId[it.recipeId]) })
                }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanningUiState())

    fun previousWeek() = monday.update { it.minusWeeks(1) }

    fun nextWeek() = monday.update { it.plusWeeks(1) }

    fun thisWeek() {
        monday.value = WeekPlan.mondayOf(LocalDate.now())
    }

    fun add(day: LocalDate, recipes: List<Recipe>) =
        store.update { plan -> recipes.fold(plan) { acc, recipe -> acc.add(day, recipe) } }

    fun remove(day: LocalDate, mealId: String) = store.update { it.remove(day, mealId) }

    fun setServings(day: LocalDate, mealId: String, servings: Int) = store.update {
        it.setServings(
            day,
            mealId,
            servings
        )
    }

    fun consumeMessage() = ui.update { it.copy(message = null) }

    fun consumeCreated() = ui.update { it.copy(listCreated = false) }

    fun createShoppingList() {
        val s = state.value
        val selections = store.plan.value.selections(s.monday, s.library)
        if (selections.isEmpty() || s.creating) return
        ui.update { it.copy(creating = true) }
        viewModelScope.launch {
            val list = ensureShoppingList()
            if (list == null) {
                ui.update {
                    it.copy(
                        creating = false,
                        message = com.smartrecipes.shared.i18n.UiText.of(R.string.error_sign_in_again)
                    )
                }
                return@launch
            }
            addRecipes(list, selections)
            // Rangement par l'IA (fusion des doublons, noms clairs) ; la liste reste utilisable sans.
            runCatching { tidyShoppingList(list) }
            ui.update { it.copy(creating = false, listCreated = true) }
        }
    }
}
