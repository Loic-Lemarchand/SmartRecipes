package com.smartrecipes.mobile.pinned

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.springyClickable
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.domain.model.Recipe

object PinnedTestTags {
    const val BOARD = "pinned_board"
    const val DIALOG = "pinned_dialog"
}

/**
 * Tableau « À faire » en tête de la bibliothèque : recettes épinglées, deux par ligne. Au-delà de
 * [FOLDED_COUNT], le reste se déplie. L'épingle d'une carte la retire du tableau.
 */
@Composable
fun PinnedBoardCard(
    recipes: List<Recipe>,
    onOpen: (Recipe) -> Unit,
    onUnpin: (Recipe) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded) recipes else recipes.take(FOLDED_COUNT)
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag(PinnedTestTags.BOARD)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.PushPin,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    stringResource(R.string.pinned_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                Text(
                    pluralStringResource(R.plurals.recipes_count, recipes.size, recipes.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            shown.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { recipe ->
                        PinnedCard(
                            recipe,
                            onOpen = { onOpen(recipe) },
                            onUnpin = { onUnpin(recipe) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (recipes.size > FOLDED_COUNT) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        if (expanded) {
                            stringResource(R.string.pinned_show_less)
                        } else {
                            stringResource(R.string.pinned_show_all, recipes.size)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PinnedCard(recipe: Recipe, onOpen: () -> Unit, onUnpin: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().springyClickable(RoundedCornerShape(18.dp), onClick = onOpen),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.fillMaxWidth().height(CARD_IMAGE_HEIGHT)) {
                RecipeThumb(
                    seed = recipe.id.toString(),
                    modifier = Modifier.fillMaxSize(),
                    iconSize = 34.dp,
                    cornerRadius = 18.dp,
                    imagePath = recipe.thumbPath ?: recipe.imagePath
                )
            }
            Text(
                recipe.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        CircleIconButton(
            Icons.Rounded.PushPin,
            contentDescription = stringResource(R.string.pinned_unpin_named, recipe.title),
            onClick = onUnpin,
            bordered = false,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
        )
    }
}

/** « Épingler » / « Épinglée », en pastille posée sur la photo de la fiche. */
@Composable
fun PinPill(pinned: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val brand = SmartRecipesTheme.brand
    val colors = MaterialTheme.colorScheme
    val content = if (pinned) colors.onPrimary else brand.onGlass
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(if (pinned) colors.primary else brand.glass)
            .toggleable(value = pinned, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(18.dp)
        )
        Text(
            stringResource(if (pinned) R.string.pinned_on else R.string.pinned_pin),
            style = MaterialTheme.typography.labelLarge,
            color = content
        )
    }
}

/** Question de fin de recette, posée à la racine de la navigation, par-dessus l'écran courant. */
@Composable
fun UnpinPrompt(viewModel: PinnedViewModel = hiltViewModel()) {
    val question by viewModel.question.collectAsStateWithLifecycle()
    question?.let { UnpinDialog(it.title, onAnswer = viewModel::answer, onDismiss = viewModel::dismiss) }
}

@Composable
internal fun UnpinDialog(title: String, onAnswer: (unpin: Boolean, remember: Boolean) -> Unit, onDismiss: () -> Unit) {
    var never by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(PinnedTestTags.DIALOG),
        icon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
        title = { Text(stringResource(R.string.pinned_ask_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pinned_ask_detail, title))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = never, role = Role.Checkbox, onValueChange = { never = it })
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = never, onCheckedChange = null)
                    Column {
                        Text(stringResource(R.string.pinned_ask_never), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.pinned_ask_never_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true, never) }) { Text(stringResource(R.string.pinned_unpin)) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false, never) }) { Text(stringResource(R.string.pinned_keep)) }
        }
    )
}

/** Réglages : que faire d'une recette épinglée une fois terminée. */
@Composable
fun AfterCookingCard(value: AfterCooking, onChange: (AfterCooking) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).selectableGroup()) {
            Text(
                stringResource(R.string.pinned_setting),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            AfterCooking.entries.forEach { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = option == value,
                            role = Role.RadioButton,
                            onClick = { onChange(option) }
                        )
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = option == value, onClick = null)
                    Text(stringResource(option.label()), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private fun AfterCooking.label(): Int = when (this) {
    AfterCooking.ASK -> R.string.pinned_setting_ask
    AfterCooking.UNPIN -> R.string.pinned_setting_unpin
    AfterCooking.KEEP -> R.string.pinned_setting_keep
}

private const val FOLDED_COUNT = 4
private val CARD_IMAGE_HEIGHT = 104.dp
