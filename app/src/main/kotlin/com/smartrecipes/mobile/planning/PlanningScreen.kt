package com.smartrecipes.mobile.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.sync.LiveRefreshBox
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipePickerSheet
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.model.RecipeId
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** « lundi 9 novembre » / « Monday 9 November » (langue courante), dans une phrase. */
internal fun dayName(day: LocalDate): String =
    day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()))

private fun dayTitle(day: LocalDate): String = dayName(day).replaceFirstChar { it.uppercase() }

private fun weekStart(day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()))

/** Planning de la semaine : des recettes par jour, puis une liste de courses en un geste. */
@Composable
fun PlanningScreen(
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onListCreated: () -> Unit,
    onOpenBatch: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenShared: (String) -> Unit = onOpenRecipe,
    viewModel: PlanningViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Recette d'un autre membre de la famille : fiche en lecture seule (S28).
    val openMeal: (String) -> Unit = { id ->
        val shared = state.days.any { day -> day.meals.any { it.shared && it.meal.recipeId == id } }
        if (shared) onOpenShared(id) else onOpenRecipe(id)
    }
    val nutrition by viewModel.nutrition.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var pickingFor by remember { mutableStateOf<LocalDate?>(null) }
    var picked by remember { mutableStateOf(emptySet<RecipeId>()) }

    val context = LocalContext.current
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }
    val undo = stringResource(R.string.planning_undo)
    LaunchedEffect(state.proposed) {
        val count = state.proposed
        if (count > 0) {
            val text = if (state.proposedByAi) R.plurals.planning_proposed_ai else R.plurals.planning_proposed
            val result = snackbar.showSnackbar(
                context.resources.getQuantityString(text, count, count),
                actionLabel = undo,
                duration = SnackbarDuration.Long
            )
            // Après le message : remettre le compteur à zéro avant l'effacerait aussitôt.
            viewModel.consumeProposed()
            if (result == SnackbarResult.ActionPerformed) viewModel.undoProposal()
        }
    }
    LaunchedEffect(state.listCreated) {
        if (state.listCreated) {
            viewModel.consumeCreated()
            onListCreated()
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.planning_short),
                subtitle = stringResource(R.string.planning_week_of, weekStart(state.monday)),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            ) {
                if (state.mealCount >= 2) {
                    IconButton(onClick = { onOpenBatch(state.monday.toString()) }) {
                        Icon(Icons.Rounded.Kitchen, contentDescription = stringResource(R.string.batch_title))
                    }
                }
                IconButton(onClick = viewModel::proposeWeek, enabled = !state.proposing) {
                    if (state.proposing) {
                        AiSpinner(size = 24.dp)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = stringResource(R.string.planning_propose))
                    }
                }
                IconButton(onClick = viewModel::previousWeek) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.planning_previous_week)
                    )
                }
                IconButton(onClick = viewModel::nextWeek) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.planning_next_week)
                    )
                }
            }
        },
        bottomBar = {
            PrimaryButton(
                when {
                    state.mealCount == 0 -> stringResource(R.string.planning_add_to_week)
                    state.followsShopping ->
                        pluralStringResource(R.plurals.planning_open_list, state.mealCount, state.mealCount)
                    else -> pluralStringResource(R.plurals.planning_create_list, state.mealCount, state.mealCount)
                },
                onClick = viewModel::createShoppingList,
                enabled = state.mealCount > 0,
                loading = state.creating,
                icon = Icons.Rounded.ShoppingCart,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = ScreenPadding, vertical = 14.dp)
            )
        }
    ) { padding ->
        LiveRefreshBox(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.monday != WeekPlan.mondayOf(LocalDate.now())) {
                    item {
                        TextButton(
                            onClick = viewModel::thisWeek
                        ) { Text(stringResource(R.string.planning_this_week)) }
                    }
                }
                items(state.days, key = { it.date.toString() }) { day ->
                    DayCard(
                        day = day,
                        onAdd = {
                            picked = emptySet()
                            pickingFor = day.date
                        },
                        onOpenRecipe = openMeal,
                        onRemove = { viewModel.remove(day.date, it) },
                        onServings = { id, servings -> viewModel.setServings(day.date, id, servings) }
                    )
                }
                if (state.mealCount > 0) {
                    item(key = "nutrition") { WeekNutritionCard(nutrition, onEstimate = viewModel::estimateNutrition) }
                }
            }
        }
    }

    pickingFor?.let { day ->
        RecipePickerSheet(
            title = stringResource(R.string.planning_add_to_day, dayName(day)),
            recipes = state.library,
            selected = picked,
            onToggle = { recipe -> picked = if (recipe.id in picked) picked - recipe.id else picked + recipe.id },
            onDismiss = { pickingFor = null },
            confirmLabel = if (picked.isEmpty()) {
                stringResource(R.string.shopping_pick_recipes)
            } else {
                pluralStringResource(R.plurals.shopping_add_n_recipes, picked.size, picked.size)
            },
            onConfirm = {
                viewModel.add(day, state.library.filter { it.id in picked })
                pickingFor = null
            }
        )
    }
}

@Composable
private fun DayCard(
    day: DayUi,
    onAdd: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onRemove: (String) -> Unit,
    onServings: (String, Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val today = day.date == LocalDate.now()
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(if (today) 2.dp else 1.dp, if (today) colors.primary else colors.outlineVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Pastille du jour du mois (refonte 2026-12-13), basilic pour aujourd'hui.
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (today) colors.primary else colors.surfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        day.date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (today) colors.onPrimary else colors.onSurface
                    )
                }
                Text(
                    dayTitle(day.date) + if (today) " · " + stringResource(R.string.today) else "",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onAdd) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.add), modifier = Modifier.padding(start = 4.dp))
                }
            }
            day.meals.forEach { meal -> MealRow(meal, onOpenRecipe, onRemove, onServings) }
        }
    }
}

@Composable
private fun MealRow(
    meal: MealUi,
    onOpenRecipe: (String) -> Unit,
    onRemove: (String) -> Unit,
    onServings: (String, Int) -> Unit
) {
    val recipe = meal.recipe
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        RecipeThumb(
            seed = meal.meal.recipeId,
            modifier = Modifier.size(44.dp),
            iconSize = 20.dp,
            cornerRadius = 12.dp,
            imagePath = recipe?.thumbPath ?: recipe?.imagePath
        )
        Text(
            recipe?.title ?: meal.meal.title.ifBlank { stringResource(R.string.recipe_deleted) },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = recipe != null) { recipe?.let { onOpenRecipe(it.id.toString()) } }
                .padding(vertical = 6.dp)
        )
        if (recipe != null) {
            val servings = meal.meal.servings
            IconButton(onClick = { onServings(meal.meal.id, servings - 1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.detail_fewer_servings))
            }
            Text(
                pluralStringResource(R.plurals.planning_servings_short, meal.meal.servings, meal.meal.servings),
                style = MaterialTheme.typography.labelLarge
            )
            IconButton(onClick = { onServings(meal.meal.id, servings + 1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.detail_more_servings))
            }
        }
        IconButton(onClick = { onRemove(meal.meal.id) }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.planning_remove))
        }
    }
}
