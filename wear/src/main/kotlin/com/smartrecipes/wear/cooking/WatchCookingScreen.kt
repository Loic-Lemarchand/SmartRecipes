package com.smartrecipes.wear.cooking

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepIngredients
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.kitchen.CookingSession
import com.smartrecipes.shared.kitchen.KitchenEngine
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath
import com.smartrecipes.wear.R
import com.smartrecipes.wear.ui.RowButton
import com.smartrecipes.wear.ui.StepSegments
import com.smartrecipes.wear.ui.WatchList
import com.smartrecipes.wear.ui.note
import com.smartrecipes.wear.ui.rowModifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/**
 * Mode cuisine de la montre (EX-74, refait le 2026-12-21) : une page par étape, que l'on tourne d'un
 * balayage ou avec « Suivante », la couronne faisant défiler le texte. La montre cuisine seule ; le
 * téléphone, s'il est là, suit en direct (et inversement). [recipe] peut manquer un instant si le
 * téléphone vient de lancer une recette que la montre n'a pas encore synchronisée.
 */
@Composable
fun WatchCookingScreen(
    session: CookingSession,
    state: KitchenState,
    recipe: Recipe?,
    kitchen: KitchenEngine,
    onOpenTimers: () -> Unit
) {
    val pager = rememberPagerState(initialPage = session.stepIndex) { session.stepCount }
    // Étape changée ici par un bouton, ou sur le téléphone : la page suit.
    LaunchedEffect(session.stepIndex) {
        if (pager.currentPage != session.stepIndex) pager.animateScrollToPage(session.stepIndex)
    }
    // Page tournée du doigt : l'étape suit, une fois le geste terminé.
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage.takeIf { !pager.isScrollInProgress } }
            .filterNotNull()
            .distinctUntilChanged()
            .collect(kitchen::goTo)
    }
    HorizontalPager(state = pager) { page ->
        AnimatedPage(pageIndex = page, pagerState = pager) {
            StepPage(page, session, state, recipe, kitchen, onOpenTimers)
        }
    }
}

@Composable
private fun StepPage(
    page: Int,
    session: CookingSession,
    state: KitchenState,
    recipe: Recipe?,
    kitchen: KitchenEngine,
    onOpenTimers: () -> Unit
) {
    val step = recipe?.steps?.getOrNull(page)
    // Même recherche que le téléphone (pluriels, accents, « l'ail », « la crème »).
    val ingredients = remember(recipe, step, session.servings) {
        if (recipe == null || step == null) {
            emptyList()
        } else {
            StepIngredients.inStep(step.text, recipe.ingredients).map {
                IngredientText.line(it, recipeServings = recipe.servings, requestedServings = session.servings)
            }
        }
    }
    val text = remember(recipe, step, session.servings) {
        if (recipe == null || step == null) "" else StepQuantities.text(recipe, step, session.servings)
    }
    val seconds = remember(step) { step?.let { it.timerSeconds ?: TimerDetector.detect(it.text) } }
    val here = state.timers.filter { it.recipeId == session.recipeId && it.stepIndex == page }
    val elsewhere = state.copy(timers = state.timers - here.toSet()).mostUrgent
    val last = page == session.stepCount - 1

    WatchList {
        item(key = "header", contentType = "header") { StepHeader(page, session.stepCount) }
        if (elsewhere != null) {
            item(key = "elsewhere", contentType = "timer") { TimerChip(elsewhere, onOpenTimers, rowModifier()) }
        }
        if (step == null) {
            note(UiText.of(R.string.watch_syncing_recipe))
        } else {
            item(key = "text", contentType = "text") {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                )
            }
        }
        if (ingredients.isNotEmpty()) {
            item(key = "ingredients", contentType = "ingredients") { StepIngredientLines(ingredients) }
        }
        if (seconds != null && state.timerFor(session.recipeId, page) == null) {
            item(key = "start", contentType = "entry") {
                RowButton(
                    label = stringResource(R.string.watch_start_timer, TimerMath.formatClock(seconds)),
                    onClick = { kitchen.startTimer(session.recipeId, session.title, page, seconds) },
                    icon = Icons.Rounded.Timer,
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }
        timerCards(here, kitchen)
        // Juste sous l'étape, et non contre le bas de l'écran : visible sans défiler sur une étape courte.
        item(key = "next", contentType = "entry") {
            RowButton(
                label = stringResource(if (last) R.string.watch_finish else R.string.watch_next_step),
                onClick = { if (last) kitchen.finish(cooked = true) else kitchen.goTo(page + 1) },
                icon = if (last) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                primary = true
            )
        }
        if (page > 0) {
            item(key = "previous", contentType = "entry") {
                RowButton(
                    label = stringResource(com.smartrecipes.shared.R.string.kitchen_step, page),
                    onClick = { kitchen.goTo(page - 1) },
                    icon = Icons.AutoMirrored.Rounded.ArrowBack
                )
            }
        }
        item(key = "stop", contentType = "entry") {
            RowButton(
                label = stringResource(R.string.watch_stop_cooking),
                onClick = { kitchen.finish(cooked = false) },
                icon = Icons.Rounded.Stop,
                iconTint = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
private fun StepHeader(step: Int, count: Int) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(com.smartrecipes.shared.R.string.kitchen_step_of, step + 1, count),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        StepSegments(step, count, Modifier.padding(top = 6.dp, bottom = 4.dp).fillMaxWidth(SEGMENTS_WIDTH))
    }
}

@Composable
private fun StepIngredientLines(lines: List<String>) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        lines.forEach { line ->
            Text(
                "• $line",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

private fun TransformingLazyColumnScope.timerCards(timers: List<KitchenTimer>, kitchen: KitchenEngine) = items(
    count = timers.size,
    key = { timers[it].id },
    contentType = { "timerCard" }
) { index -> TimerCard(timers[index], kitchen, rowModifier()) }

/** Tous les minuteurs en cours, toutes étapes et recettes confondues. */
@Composable
fun WatchTimersScreen(timers: List<KitchenTimer>, kitchen: KitchenEngine) = WatchList {
    item(key = "title", contentType = "header") {
        Text(stringResource(R.string.watch_timers), style = MaterialTheme.typography.titleMedium)
    }
    if (timers.isEmpty()) note(UiText.of(R.string.watch_no_timers))
    timerCards(timers, kitchen)
}

/**
 * Écran allumé pendant la cuisine (Ex. 35.6), mais deux minutes au plus après le dernier geste ou
 * changement d'étape (2026-12-21) : ensuite la montre passe en mode ambiant, où l'étape reste
 * lisible ([AmbientCooking]). Avant, l'écran restait à pleine luminosité pendant toute la recette.
 */
@Composable
fun KeepScreenOnWhileUsed(stepIndex: Int?, interactions: Flow<Int>) {
    val window = LocalActivity.current?.window ?: return
    LaunchedEffect(window, stepIndex, interactions) {
        interactions.collectLatest {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            delay(SCREEN_ON_MILLIS)
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    DisposableEffect(window) {
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

private const val SCREEN_ON_MILLIS = 120_000L
private const val SEGMENTS_WIDTH = 0.7f
