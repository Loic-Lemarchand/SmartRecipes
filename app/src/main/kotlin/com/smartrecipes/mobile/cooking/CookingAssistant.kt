package com.smartrecipes.mobile.cooking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.safety.AiResultKind
import com.smartrecipes.mobile.safety.ReportAiButton
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.domain.ai.AssistantAction
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.kitchen.TimerMath

object CookingAssistantTestTags {
    const val OPEN = "assistant_open"
    const val INPUT = "assistant_input"
    const val CHAT = "assistant_chat"
    const val ACTION = "assistant_action"
}

/**
 * Entrée de l'assistant en forme de champ de saisie, sous l'étape (panneau de cuisine) ou sur la
 * fiche ([aboutRecipe]) : un toucher ouvre la conversation. « Reprendre » si des échanges existent déjà.
 */
@Composable
fun AssistantEntry(
    hasConversation: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    aboutRecipe: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = colors.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 4.dp)
            .testTag(CookingAssistantTestTags.OPEN)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                stringResource(
                    when {
                        hasConversation -> R.string.assistant_resume
                        aboutRecipe -> R.string.assistant_prompt_recipe
                        else -> R.string.assistant_prompt
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

/**
 * Gestes que l'écran exécute pour l'assistant (minuteurs, étape, personnes) : panneau de cuisine,
 * ou fiche quand la recette n'est pas commencée.
 */
class KitchenGestures(
    /**
     * Minuteur libre de l'étape [step] (nulle : question posée depuis la fiche), affiché sous
     * [label] (il ne remplace pas celui de l'étape).
     */
    val startTimer: (step: Int?, seconds: Int, label: String) -> Unit,
    /** Ferme la conversation et montre l'étape (depuis la fiche : commence la recette à cette étape). */
    val goToStep: (Int) -> Unit,
    val setServings: (Int) -> Unit
)

/**
 * Conversation de l'assistant, à la place de l'étape dans le panneau de cuisine ou dans une
 * feuille de la fiche ([stepIndex] nul : recette pas commencée) : bulles question / réponse,
 * gestes sous chaque réponse (catalogue `AssistantAction`), saisie en bas.
 */
@Composable
fun AssistantChat(
    recipe: Recipe,
    stepIndex: Int?,
    viewModel: CookingAssistantViewModel,
    state: AssistantUi,
    gestures: KitchenGestures,
    modifier: Modifier = Modifier
) {
    var substitution by remember { mutableStateOf<PendingSubstitution?>(null) }
    Column(modifier.fillMaxWidth().testTag(CookingAssistantTestTags.CHAT)) {
        AssistantHeader(
            recipe = recipe,
            stepIndex = stepIndex,
            canClear = state.messages.isNotEmpty() && !state.asking,
            onBack = viewModel::close,
            onClear = viewModel::clear
        )
        val list = rememberLazyListState()
        LaunchedEffect(state.messages.size, state.asking) {
            if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.size)
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AssistantIntro(
                    showSuggestions = state.messages.isEmpty(),
                    onSuggestion = { suggestion, text ->
                        if (suggestion.askNow) viewModel.ask(recipe, stepIndex, text) else viewModel.onQuestion(text)
                    }
                )
            }
            itemsIndexed(state.messages) { index, message ->
                AssistantExchangeItem(
                    message = message,
                    actions = {
                        AssistantActions(
                            recipe = recipe,
                            message = message,
                            cooking = stepIndex != null,
                            onAction = { actionIndex, action, doneLabel ->
                                when (action) {
                                    is AssistantAction.Timer, is AssistantAction.Oven -> {
                                        val (seconds, label) = doneLabel.timer ?: return@AssistantActions
                                        gestures.startTimer(message.stepIndex, seconds, label)
                                        viewModel.markDone(index, actionIndex, doneLabel.text)
                                    }
                                    is AssistantAction.Servings -> {
                                        gestures.setServings(action.servings)
                                        viewModel.markDone(index, actionIndex, doneLabel.text)
                                    }
                                    is AssistantAction.Step -> gestures.goToStep(action.stepIndex)
                                    is AssistantAction.Shopping -> viewModel.addToShopping(index, actionIndex, action)
                                    is AssistantAction.Substitute ->
                                        substitution = PendingSubstitution(index, actionIndex, action)
                                }
                            }
                        )
                    },
                    onRetry = { viewModel.retry(recipe) }
                )
            }
        }
        AssistantInput(
            question = state.question,
            asking = state.asking,
            onQuestion = viewModel::onQuestion,
            onSend = { viewModel.ask(recipe, stepIndex) }
        )
    }
    substitution?.let { pending ->
        val copyTitle = stringResource(R.string.assistant_copy_title, recipe.title)
        SubstituteDialog(
            recipe = recipe,
            action = pending.action,
            onChoice = { inCopy ->
                viewModel.substitute(
                    pending.messageIndex,
                    pending.actionIndex,
                    recipe,
                    pending.action,
                    inCopy,
                    copyTitle
                )
                substitution = null
            },
            onDismiss = { substitution = null }
        )
    }
}

/** Remplacement en attente du choix « dans cette recette » / « dans une copie ». */
private data class PendingSubstitution(
    val messageIndex: Int,
    val actionIndex: Int,
    val action: AssistantAction.Substitute
)

/** Texte affiché une fois le geste fait ; [timer] : durée et libellé du minuteur à lancer. */
private class DoneLabel(val text: UiText, val timer: Pair<Int, String>? = null)

@Composable
private fun AssistantHeader(
    recipe: Recipe,
    stepIndex: Int?,
    canClear: Boolean,
    onBack: () -> Unit,
    onClear: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.assistant_back))
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.assistant_title), style = MaterialTheme.typography.titleMedium)
            Text(
                if (stepIndex == null) {
                    stringResource(R.string.assistant_about_recipe, recipe.title)
                } else {
                    stringResource(
                        R.string.assistant_about_step,
                        stepIndex + 1,
                        recipe.steps.getOrNull(stepIndex)?.text.orEmpty()
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (canClear) {
            TextButton(onClick = onClear) { Text(stringResource(R.string.assistant_new)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantIntro(showSuggestions: Boolean, onSuggestion: (Suggestion, String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            AiAvatar()
            Text(
                stringResource(R.string.assistant_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
        if (showSuggestions) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CookingAssistantViewModel.SUGGESTIONS.forEach { suggestion ->
                    val text = stringResource(suggestion.text)
                    SuggestionChip(
                        onClick = { onSuggestion(suggestion, text) },
                        label = { Text(text) },
                        shape = CircleShape
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiAvatar() {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(28.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.onPrimaryContainer,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Une question (bulle à droite) et sa réponse (à gauche), ou l'attente, ou l'erreur. */
@Composable
private fun AssistantExchangeItem(message: AssistantMessage, actions: @Composable () -> Unit, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuestionBubble(message.question)
        Row(verticalAlignment = Alignment.Top) {
            AiAvatar()
            Column(Modifier.padding(start = 10.dp).weight(1f, fill = false)) {
                when {
                    message.pending -> AiThinking(
                        listOf(
                            stringResource(R.string.assistant_thinking_1),
                            stringResource(R.string.assistant_thinking_2)
                        ),
                        size = 40.dp,
                        showElapsed = false
                    )
                    message.error != null -> AssistantError(message.error.asString(), onRetry)
                    else -> AssistantAnswer(message, actions)
                }
            }
        }
    }
}

/** Message de l'utilisateur, à droite. */
@Composable
internal fun QuestionBubble(text: String) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
            color = colors.primary,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

/** Réponse de l'IA, signalée comme telle. */
@Composable
internal fun AnswerBubble(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
        color = colors.surfaceContainerHigh
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            Text(
                stringResource(R.string.ai_answer_label),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
internal fun AssistantError(text: String, onRetry: () -> Unit) {
    Column {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.retry), modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun AssistantAnswer(message: AssistantMessage, actions: @Composable () -> Unit) {
    val reply = message.reply ?: return
    AnswerBubble(reply.answer)
    actions()
    message.actionError?.let {
        Text(
            it.asString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
    ReportAiButton(AiResultKind.ANSWER, excerpt = "${message.question} — ${reply.answer}")
}

/**
 * Boutons des gestes d'une réponse ; un geste impossible pour cette recette (étape ou ingrédient
 * absent, recette sans nombre de personnes) n'est pas montré.
 */
@Composable
private fun AssistantActions(
    recipe: Recipe,
    message: AssistantMessage,
    cooking: Boolean,
    onAction: (Int, AssistantAction, DoneLabel) -> Unit
) {
    val reply = message.reply ?: return
    val ingredients = recipe.ingredients.sortedBy { it.position }
    reply.actions.forEachIndexed { index, action ->
        val gesture = gestureFor(action, recipe, ingredients, cooking) ?: return@forEachIndexed
        ActionButton(
            text = gesture.text,
            icon = gesture.icon,
            done = message.done[index]?.asString(),
            busy = message.busy == index,
            onClick = { onAction(index, action, gesture.done) }
        )
    }
}

/** Bouton d'un geste : texte, icône et texte une fois fait. */
private class Gesture(val text: String, val icon: ImageVector, val done: DoneLabel)

@Composable
private fun gestureFor(
    action: AssistantAction,
    recipe: Recipe,
    ingredients: List<Ingredient>,
    cooking: Boolean
): Gesture? = when (action) {
    is AssistantAction.Timer -> {
        val clock = TimerMath.formatClock(action.seconds)
        val label = action.label.ifBlank { stringResource(R.string.timer) }
        Gesture(
            stringResource(R.string.assistant_timer_action, label, clock),
            Icons.Outlined.Timer,
            DoneLabel(UiText.Res(R.string.assistant_timer_started, listOf(clock)), action.seconds to label)
        )
    }
    is AssistantAction.Oven -> {
        val clock = TimerMath.formatClock(action.preheatSeconds)
        Gesture(
            stringResource(R.string.assistant_action_oven, action.temperatureC, clock),
            Icons.Outlined.LocalFireDepartment,
            DoneLabel(
                UiText.Res(R.string.assistant_timer_started, listOf(clock)),
                action.preheatSeconds to stringResource(R.string.assistant_oven_label, action.temperatureC)
            )
        )
    }
    is AssistantAction.Step -> if (action.stepIndex in recipe.steps.indices) {
        Gesture(
            stringResource(
                if (cooking) R.string.assistant_action_step else R.string.assistant_action_start_step,
                action.stepIndex + 1
            ),
            if (cooking) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.PlayArrow,
            DoneLabel(UiText.Raw(""))
        )
    } else {
        null
    }
    is AssistantAction.Servings -> if (recipe.servings != null) {
        Gesture(
            pluralStringResource(R.plurals.assistant_action_servings, action.servings, action.servings),
            Icons.Outlined.Groups,
            DoneLabel(UiText.Plural(R.plurals.assistant_action_servings_done, action.servings))
        )
    } else {
        null
    }
    is AssistantAction.Shopping -> Gesture(
        stringResource(R.string.assistant_action_shopping, action.item),
        Icons.Outlined.ShoppingCart,
        DoneLabel(UiText.Raw(""))
    )
    is AssistantAction.Substitute -> if (action.ingredientIndex in ingredients.indices) {
        Gesture(
            stringResource(R.string.assistant_action_substitute, action.replacement),
            Icons.Outlined.SwapHoriz,
            DoneLabel(UiText.Raw(""))
        )
    } else {
        null
    }
}

/** Bouton « Cuisson des pâtes · 10:00 » ; une fois fait, grisé avec [done] et une coche. */
@Composable
private fun ActionButton(text: String, icon: ImageVector, done: String?, busy: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = done == null && !busy,
        shape = CircleShape,
        modifier = Modifier.padding(top = 8.dp).testTag(CookingAssistantTestTags.ACTION)
    ) {
        Icon(
            if (done != null) Icons.Rounded.Check else icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Text(done ?: text, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Choix du remplacement : dans la recette ou dans une copie (étapes réécrites par l'IA, s'il y en a). */
@Composable
private fun SubstituteDialog(
    recipe: Recipe,
    action: AssistantAction.Substitute,
    onChoice: (inCopy: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val ingredient = recipe.ingredients.sortedBy { it.position }.getOrNull(action.ingredientIndex) ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.SwapHoriz, contentDescription = null) },
        title = { Text(stringResource(R.string.assistant_substitute_title)) },
        text = {
            val stepNumbers = action.steps.keys.filter { it in recipe.steps.indices }.sorted()
            Text(
                if (stepNumbers.isEmpty()) {
                    stringResource(
                        R.string.assistant_substitute_text,
                        IngredientText.line(ingredient),
                        action.replacement
                    )
                } else {
                    stringResource(
                        R.string.assistant_substitute_text_steps,
                        IngredientText.line(ingredient),
                        action.replacement,
                        stepNumbers.joinToString(", ") { (it + 1).toString() }
                    )
                }
            )
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onChoice(false) }) { Text(stringResource(R.string.assistant_substitute_here)) }
                TextButton(onClick = { onChoice(true) }) { Text(stringResource(R.string.assistant_substitute_copy)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

@Composable
internal fun AssistantInput(
    question: String,
    asking: Boolean,
    onQuestion: (String) -> Unit,
    onSend: () -> Unit,
    placeholder: Int = R.string.assistant_placeholder
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = question,
            onValueChange = onQuestion,
            placeholder = { Text(stringResource(placeholder)) },
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.weight(1f).testTag(CookingAssistantTestTags.INPUT)
        )
        FilledIconButton(
            onClick = onSend,
            enabled = !asking && question.trim().length >= 2,
            modifier = Modifier.padding(start = 8.dp).size(48.dp)
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(R.string.assistant_send))
        }
    }
}
