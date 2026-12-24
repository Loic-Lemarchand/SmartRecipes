package com.smartrecipes.mobile.cooking

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepIngredients
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.kitchen.KitchenState
import com.smartrecipes.shared.kitchen.KitchenTimer
import com.smartrecipes.shared.kitchen.TimerMath

/** Sous cette hauteur, écran « bas » : téléphone couché, posé sur un support. */
internal const val COMPACT_HEIGHT_DP = 600

private const val TINY_TEXT = 40
private const val SHORT_TEXT = 90
private const val MEDIUM_TEXT = 220
private const val MAX_SERVINGS = 50

/** Largeur de la quantité dans la liste d'une étape : les noms restent alignés. */
private val QUANTITY_WIDTH = 72.dp

/**
 * Une étape : texte en grand, minuteur, puis ses ingrédients. Téléphone couché : le texte à gauche,
 * le minuteur et les ingrédients à droite, chacun défile de son côté.
 */
@Composable
internal fun StepPage(recipe: Recipe, index: Int, servings: Int?, state: KitchenState, actions: CookingActions) {
    val step = recipe.steps[index]
    val text = remember(recipe, index, servings) { StepQuantities.text(recipe, step, servings) }
    val configuration = LocalConfiguration.current
    val sideBySide = configuration.screenHeightDp < COMPACT_HEIGHT_DP &&
        configuration.screenWidthDp > configuration.screenHeightDp
    if (sideBySide) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                Text(text, style = MaterialTheme.typography.headlineSmall)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                StepTimer(recipe, index, state, actions)
                StepIngredientList(recipe, index, servings)
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Text(text, style = stepStyle(text.length))
            StepTimer(recipe, index, state, actions)
            StepIngredientList(recipe, index, servings)
        }
    }
}

/** Plus l'étape est courte, plus elle est écrite gros : lisible depuis le plan de travail. */
@Composable
private fun stepStyle(length: Int): TextStyle {
    val typography = MaterialTheme.typography
    return when {
        length <= TINY_TEXT -> typography.displaySmall.copy(fontSize = 42.sp, lineHeight = 48.sp)
        length <= SHORT_TEXT -> typography.headlineLarge.copy(lineHeight = 42.sp)
        length <= MEDIUM_TEXT -> typography.headlineMedium.copy(lineHeight = 37.sp)
        else -> typography.headlineSmall.copy(lineHeight = 33.sp)
    }
}

@Composable
private fun StepTimer(recipe: Recipe, index: Int, state: KitchenState, actions: CookingActions) {
    val step = recipe.steps[index]
    // Durée enregistrée, sinon lue dans le texte (« cuire 20 min ») : vaut aussi pour les anciennes recettes.
    val seconds = step.timerSeconds ?: TimerDetector.detect(step.text)
    val timer = state.timerFor(recipe.id.toString(), index)
    when {
        timer != null -> TimerCard(
            timer = timer,
            now = state.now,
            onToggle = { actions.onToggleTimer(timer.id) },
            onAddMinute = { actions.onAddMinute(timer.id) },
            onStop = { actions.onStopTimer(timer.id) }
        )
        seconds != null && seconds > 0 -> Button(
            onClick = { actions.onStartTimer(index, seconds) },
            modifier = Modifier.fillMaxWidth().height(60.dp).testTag(CookingPanelTestTags.START_TIMER),
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = SmartRecipesTheme.brand.accent,
                contentColor = SmartRecipesTheme.brand.onAccent
            )
        ) {
            Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(24.dp))
            Box(Modifier.width(10.dp))
            Text(
                stringResource(R.string.timer_start_with, TimerMath.formatClock(seconds)),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun StepIngredientList(recipe: Recipe, index: Int, servings: Int?) {
    // Corrigé le 2026-11-08 : ingrédients trouvés malgré pluriels, accents, « l'ail », « la crème »
    // (StepIngredients), et toujours avec leur quantité, ajustée aux portions choisies : le texte
    // d'origine d'un import IA ne contient souvent que le nom.
    val found = remember(recipe, index) { StepIngredients.inStep(recipe.steps[index].text, recipe.ingredients) }
    // Revue utilisateur 2026-12-14 : à la première étape, si aucun nom n'est cité (« Couper la viande »
    // pour « veau (épaule) »), toute la liste en « Mise en place » plutôt que rien.
    val miseEnPlace = index == 0 && found.isEmpty()
    val shown = if (miseEnPlace) recipe.ingredients else found
    if (shown.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(
            stringResource(if (miseEnPlace) R.string.cooking_mise_en_place else R.string.cooking_for_this_step)
        )
        IngredientCard(shown, recipe.servings, servings)
    }
}

/** Ingrédients dans une carte : quantité en gras à gauche, nom à droite, sur toute la largeur. */
@Composable
internal fun IngredientCard(ingredients: List<Ingredient>, recipeServings: Int?, servings: Int?) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        ingredients.forEachIndexed { i, ingredient ->
            if (i > 0) HorizontalDivider(color = colors.outlineVariant)
            val quantity = IngredientText.quantity(
                ingredient,
                recipeServings = recipeServings,
                requestedServings = servings
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (quantity.isNotEmpty()) {
                    Text(
                        quantity,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primary,
                        modifier = Modifier.widthIn(min = QUANTITY_WIDTH)
                    )
                }
                Text(
                    listOfNotNull(ingredient.name, ingredient.note?.takeIf { it.isNotBlank() }).joinToString(", "),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Toute la liste sans quitter l'étape (la fiche n'est plus visible derrière l'écran de cuisine),
 * avec le nombre de personnes : les quantités de la liste et des étapes suivent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CookingIngredientsSheet(recipe: Recipe, servings: Int?, onServings: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        CookingIngredients(recipe, servings, onServings)
    }
}

@Composable
internal fun CookingIngredients(recipe: Recipe, servings: Int?, onServings: (Int) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.detail_tab_ingredients),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            val people = servings ?: recipe.servings
            if (recipe.servings != null && people != null) ServingsStepper(people, onServings)
        }
        // Une carte par section (« Pâte », « Garniture »), dans l'ordre de la recette.
        val groups = remember(recipe) {
            recipe.ingredients.sortedBy { it.position }.fold(emptyList<List<Ingredient>>()) { all, ingredient ->
                val previous = all.lastOrNull()
                if (previous != null && previous.first().group == ingredient.group) {
                    all.dropLast(1) + listOf(previous + ingredient)
                } else {
                    all + listOf(listOf(ingredient))
                }
            }
        }
        groups.forEach { group ->
            group.first().group?.takeIf { it.isNotBlank() }?.let { SectionLabel(it) }
            IngredientCard(group, recipe.servings, servings)
        }
    }
}

/** Nombre de personnes, modifiable pendant la recette : les quantités suivent aussitôt. */
@Composable
internal fun ServingsStepper(servings: Int, onServings: (Int) -> Unit) {
    Row(
        Modifier.clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { onServings(servings - 1) }, enabled = servings > 1) {
            Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.detail_fewer_servings))
        }
        Text(
            pluralStringResource(R.plurals.servings_short, servings, servings),
            style = MaterialTheme.typography.titleSmall
        )
        IconButton(onClick = { onServings(servings + 1) }, enabled = servings < MAX_SERVINGS) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.detail_more_servings))
        }
    }
}

/** Minuteur de l'étape, lisible de loin : temps restant en très grand. */
@Composable
internal fun TimerCard(
    timer: KitchenTimer,
    now: Long,
    onToggle: () -> Unit,
    onAddMinute: () -> Unit,
    onStop: () -> Unit
) {
    val brand = SmartRecipesTheme.brand
    val colors = MaterialTheme.colorScheme
    val finished = timer.finished(now)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (finished) colors.errorContainer else colors.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        finished -> stringResource(R.string.timer_finished)
                        timer.running -> stringResource(R.string.timer)
                        else -> stringResource(R.string.timer_paused)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant
                )
                Text(
                    TimerMath.formatClock(timer.remainingSeconds(now)),
                    style = MaterialTheme.typography.displaySmall.copy(fontSize = 52.sp, lineHeight = 56.sp)
                )
            }
            if (!finished) {
                FilledTonalIconButton(onClick = onToggle, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (timer.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (timer.running) R.string.timer_pause else R.string.timer_resume
                        ),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
        LinearProgressIndicator(
            progress = { timer.progress(now) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = brand.accent,
            trackColor = colors.outlineVariant,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onAddMinute,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.timer_add_minute))
            }
            OutlinedButton(
                onClick = onStop,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Box(Modifier.width(6.dp))
                Text(stringResource(if (finished) R.string.timer_stop_alarm else R.string.stop))
            }
        }
    }
}
