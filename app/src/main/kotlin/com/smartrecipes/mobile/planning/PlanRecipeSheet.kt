package com.smartrecipes.mobile.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.model.Recipe
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object PlanRecipeTestTags {
    const val OPEN = "plan_recipe_open"
    fun day(day: LocalDate) = "plan_recipe_day_$day"
}

/** Un jour proposé sur la fiche : le repas de cette recette s'il est prévu, et les autres repas du jour. */
internal data class PlanDayChoice(val date: LocalDate, val meal: PlannedMeal?, val others: List<String>)

/** Aujourd'hui et les 13 jours suivants : assez pour prévoir cette semaine et la suivante. */
internal fun planDayChoices(plan: WeekPlan, recipeId: String, today: LocalDate): List<PlanDayChoice> =
    (0L until PLAN_DAYS).map(today::plusDays).map { day ->
        val (mine, others) = plan.meals(day).partition { it.recipeId == recipeId }
        PlanDayChoice(day, mine.firstOrNull(), others.map { it.title }.filter { it.isNotBlank() })
    }

/** Retire [recipeId] de ce [day], même prévue plusieurs fois. */
internal fun WeekPlan.removeRecipe(day: LocalDate, recipeId: String): WeekPlan =
    meals(day).filter { it.recipeId == recipeId }.fold(this) { plan, meal -> plan.remove(day, meal.id) }

/** Ajout de la recette au planning depuis sa fiche (demandé le 2027-01-01). */
@HiltViewModel
class PlanRecipeViewModel @Inject constructor(
    private val store: WeekPlanStore,
    private val shopping: PlanShoppingUpdater
) : ViewModel() {

    val plan: StateFlow<WeekPlan> = store.plan

    /** Prévoit la recette ce jour-là pour [servings] personnes, ou l'en retire si elle y est déjà. */
    fun toggle(day: LocalDate, recipe: Recipe, servings: Int?) = change(day) { plan ->
        val id = recipe.id.toString()
        if (plan.meals(day).any { it.recipeId == id }) {
            plan.removeRecipe(day, id)
        } else {
            plan.add(day, recipe, servings = servings)
        }
    }

    fun setServings(day: LocalDate, mealId: String, servings: Int) =
        change(day) { it.setServings(day, mealId, servings) }

    private fun change(day: LocalDate, transform: (WeekPlan) -> WeekPlan) {
        viewModelScope.launch {
            store.current()
            store.update(transform)
            shopping.changed(day)
        }
    }
}

/** « Ajouter au planning » sous le titre de la fiche ; déjà prévue, le prochain jour est indiqué. */
@Composable
internal fun PlanRecipeEntry(choices: List<PlanDayChoice>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val planned = choices.filter { it.meal != null }
    val label = when (planned.size) {
        0 -> stringResource(R.string.plan_recipe_add)
        1 -> stringResource(R.string.plan_recipe_planned, choiceTitle(planned.first().date, choices.first().date))
        else -> pluralStringResource(
            R.plurals.plan_recipe_planned_more,
            planned.size - 1,
            choiceTitle(planned.first().date, choices.first().date),
            planned.size - 1
        )
    }
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = colors.surface,
        border = BorderStroke(1.dp, if (planned.isEmpty()) colors.outlineVariant else colors.primary),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 4.dp)
            .testTag(PlanRecipeTestTags.OPEN)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (planned.isEmpty()) Icons.Rounded.CalendarMonth else Icons.Rounded.EventAvailable,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

/** Feuille des jours : un toucher prévoit la recette ou l'en retire, tout de suite. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanRecipeSheet(
    recipe: Recipe,
    servings: Int?,
    onDismiss: () -> Unit,
    viewModel: PlanRecipeViewModel = hiltViewModel()
) {
    val plan by viewModel.plan.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        PlanRecipeContent(
            title = recipe.title,
            choices = planDayChoices(plan, recipe.id.toString(), today),
            followsShopping = plan.followsShopping(WeekPlan.mondayOf(today)) ||
                plan.followsShopping(WeekPlan.mondayOf(today).plusWeeks(1)),
            onToggle = { day -> viewModel.toggle(day, recipe, servings) },
            onServings = viewModel::setServings,
            onDone = onDismiss,
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@Composable
internal fun PlanRecipeContent(
    title: String,
    choices: List<PlanDayChoice>,
    followsShopping: Boolean,
    onToggle: (LocalDate) -> Unit,
    onServings: (LocalDate, String, Int) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
            Text(stringResource(R.string.plan_recipe_add), style = MaterialTheme.typography.titleLarge)
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(choices, key = { it.date.toString() }) { choice ->
                PlanDayRow(choice, today = choices.first().date, onToggle = onToggle, onServings = onServings)
            }
        }
        if (followsShopping) {
            Text(
                stringResource(R.string.plan_recipe_follows),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 8.dp)
            )
        }
        PrimaryButton(
            stringResource(R.string.plan_recipe_done),
            onClick = onDone,
            modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp)
        )
    }
}

@Composable
private fun PlanDayRow(
    choice: PlanDayChoice,
    today: LocalDate,
    onToggle: (LocalDate) -> Unit,
    onServings: (LocalDate, String, Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onToggle(choice.date) }
            .testTag(PlanRecipeTestTags.day(choice.date))
            .padding(start = 8.dp, end = ScreenPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = choice.meal != null, onCheckedChange = { onToggle(choice.date) })
        Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                choiceTitle(choice.date, today).replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.titleSmall
            )
            if (choice.others.isNotEmpty()) {
                Text(
                    choice.others.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        choice.meal?.let { meal ->
            IconButton(
                onClick = { onServings(choice.date, meal.id, meal.servings - 1) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.detail_fewer_servings))
            }
            Text(
                pluralStringResource(R.plurals.planning_servings_short, meal.servings, meal.servings),
                style = MaterialTheme.typography.labelLarge
            )
            IconButton(
                onClick = { onServings(choice.date, meal.id, meal.servings + 1) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.detail_more_servings))
            }
        }
    }
}

/** « aujourd'hui », « demain », puis « lundi 4 janvier » / « Monday 4 January ». */
@Composable
private fun choiceTitle(day: LocalDate, today: LocalDate): String = when (day) {
    today -> stringResource(R.string.today)
    today.plusDays(1) -> stringResource(R.string.plan_recipe_tomorrow)
    else -> dayName(day)
}

private const val PLAN_DAYS = 14L
