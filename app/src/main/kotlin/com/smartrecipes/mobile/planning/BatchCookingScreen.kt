package com.smartrecipes.mobile.planning

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.cooking.KitchenControlsViewModel
import com.smartrecipes.mobile.cooking.rememberTimerStarter
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.kitchen.BatchCooking
import com.smartrecipes.shared.kitchen.BatchPhase
import com.smartrecipes.shared.kitchen.BatchStep
import com.smartrecipes.shared.kitchen.TimerMath
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Séance de batch cooking de la semaine [monday] : étapes de ses recettes dans un seul ordre. */
@HiltViewModel
class BatchCookingViewModel @Inject constructor(
    observeLibrary: ObserveLibrary,
    store: WeekPlanStore,
    savedState: SavedStateHandle
) : ViewModel() {
    private val monday: LocalDate = savedState.get<String>("monday")?.let(LocalDate::parse)
        ?: WeekPlan.mondayOf(LocalDate.now())

    val steps: StateFlow<List<BatchStep>?> = combine(observeLibrary(), store.plan) { library, plan ->
        val byId = library.associateBy { it.id.toString() }
        BatchCooking.plan(plan.mealsOfWeek(monday).mapNotNull { byId[it.recipeId] })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/**
 * Batch cooking (2026-12-07, #13 de l'étude) : les recettes de la semaine préparées en une séance.
 * Étapes groupées par phase, recette indiquée, minuteur d'un toucher, cases à cocher.
 */
@Composable
fun BatchCookingScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BatchCookingViewModel = hiltViewModel(),
    controls: KitchenControlsViewModel = hiltViewModel()
) {
    val steps by viewModel.steps.collectAsStateWithLifecycle()
    var done by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val list = steps.orEmpty()
    // Minuteur : la recette de l'étape touchée, gardée le temps de la demande d'autorisation.
    var timerRecipe by remember { mutableStateOf<Recipe?>(null) }
    val starter = rememberTimerStarter { stepIndex, seconds ->
        timerRecipe?.let { controls.startTimer(it, stepIndex, seconds) }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.batch_title),
                subtitle = pluralStringResource(
                    R.plurals.batch_recipes,
                    list.map { it.recipe.id }.distinct().size,
                    list.map { it.recipe.id }.distinct().size
                ),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (steps != null && list.isEmpty()) {
                item { Text(stringResource(R.string.batch_empty), style = MaterialTheme.typography.bodyMedium) }
            }
            list.groupBy { it.phase }.forEach { (phase, phaseSteps) ->
                item(key = phase.name) { SectionLabel(stringResource(label(phase)), Modifier.padding(top = 12.dp)) }
                items(phaseSteps, key = { "${it.recipe.id}:${it.stepIndex}" }) { step ->
                    val key = "${step.recipe.id}:${step.stepIndex}"
                    BatchStepRow(
                        step = step,
                        done = key in done,
                        onToggle = { done = if (key in done) done - key else done + key },
                        onTimer = { seconds ->
                            timerRecipe = step.recipe
                            starter(step.stepIndex, seconds)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchStepRow(step: BatchStep, done: Boolean, onToggle: () -> Unit, onTimer: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onToggle),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(checked = done, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                step.recipe.title,
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary
            )
            Text(
                step.text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) colors.onSurfaceVariant else colors.onSurface,
                textDecoration = if (done) TextDecoration.LineThrough else null
            )
            step.timerSeconds?.takeIf { it > 0 && !done }?.let { seconds ->
                val label = stringResource(R.string.timer_start_with, TimerMath.formatClock(seconds))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.secondaryContainer)
                        .clickable(onClickLabel = label) { onTimer(seconds) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

private fun label(phase: BatchPhase): Int = when (phase) {
    BatchPhase.PREHEAT -> R.string.batch_phase_preheat
    BatchPhase.PREP -> R.string.batch_phase_prep
    BatchPhase.LONG_COOK -> R.string.batch_phase_long
    BatchPhase.COOK -> R.string.batch_phase_cook
    BatchPhase.ASSEMBLE -> R.string.batch_phase_assemble
    BatchPhase.STORE -> R.string.batch_phase_store
}
