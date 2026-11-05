package com.smartrecipes.mobile.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipePickerSheet
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.model.RecipeId
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
private val WEEK_FORMAT = DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH)

private fun dayTitle(day: LocalDate): String = day.format(DAY_FORMAT).replaceFirstChar { it.uppercase() }

/** Planning de la semaine : des recettes par jour, puis une liste de courses en un geste. */
@Composable
fun PlanningScreen(
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onListCreated: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlanningViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var pickingFor by remember { mutableStateOf<LocalDate?>(null) }
    var picked by remember { mutableStateOf(emptySet<RecipeId>()) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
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
                title = "Planning",
                subtitle = "Semaine du ${state.monday.format(WEEK_FORMAT)}",
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            ) {
                IconButton(onClick = viewModel::previousWeek) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Semaine précédente")
                }
                IconButton(onClick = viewModel::nextWeek) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Semaine suivante")
                }
            }
        },
        bottomBar = {
            PrimaryButton(
                when (state.mealCount) {
                    0 -> "Ajoutez des recettes à la semaine"
                    1 -> "Créer la liste de courses · 1 recette"
                    else -> "Créer la liste de courses · ${state.mealCount} recettes"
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
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.monday != WeekPlan.mondayOf(LocalDate.now())) {
                item { TextButton(onClick = viewModel::thisWeek) { Text("Revenir à cette semaine") } }
            }
            items(state.days, key = { it.date.toString() }) { day ->
                DayCard(
                    day = day,
                    onAdd = {
                        picked = emptySet()
                        pickingFor = day.date
                    },
                    onOpenRecipe = onOpenRecipe,
                    onRemove = { viewModel.remove(day.date, it) },
                    onServings = { id, servings -> viewModel.setServings(day.date, id, servings) }
                )
            }
        }
    }

    pickingFor?.let { day ->
        RecipePickerSheet(
            title = dayTitle(day),
            recipes = state.library,
            selected = picked,
            onToggle = { recipe -> picked = if (recipe.id in picked) picked - recipe.id else picked + recipe.id },
            onDismiss = { pickingFor = null },
            confirmLabel = if (picked.isEmpty()) "Choisissez des recettes" else "Ajouter au ${day.dayOfMonth}",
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
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(if (today) 2.dp else 1.dp, if (today) colors.primary else colors.outlineVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    dayTitle(day.date) + if (today) " · aujourd’hui" else "",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onAdd) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Ajouter", modifier = Modifier.padding(start = 4.dp))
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
            cornerRadius = 10.dp,
            imagePath = recipe?.thumbPath ?: recipe?.imagePath
        )
        Text(
            recipe?.title ?: "Recette supprimée",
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
                Icon(Icons.Rounded.Remove, contentDescription = "Moins de personnes")
            }
            Text("${meal.meal.servings} p.", style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = { onServings(meal.meal.id, servings + 1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = "Plus de personnes")
            }
        }
        IconButton(onClick = { onRemove(meal.meal.id) }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Retirer du planning")
        }
    }
}
