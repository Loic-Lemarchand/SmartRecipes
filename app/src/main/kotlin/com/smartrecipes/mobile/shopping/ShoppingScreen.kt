package com.smartrecipes.mobile.shopping

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.files.PlainTextShare
import com.smartrecipes.mobile.pricing.PriceDisclaimer
import com.smartrecipes.mobile.pricing.ShoppingCostLine
import com.smartrecipes.mobile.pricing.formatEuro
import com.smartrecipes.mobile.sync.LiveRefreshBox
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipePickerSheet
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.usecase.shopping.EditShoppingItem

object ShoppingTestTags {
    const val LIST = "shopping_list"
    const val EMPTY = "shopping_empty"
    const val ADD_FIELD = "shopping_add_field"
    const val ADD_RECIPES = "shopping_add_recipes"
    const val CLEAR_CHECKED = "shopping_clear_checked"
    const val CLEAR_ALL = "shopping_clear_all"
    const val SHARE = "shopping_share"
    const val TIDY = "shopping_tidy"
    const val EDIT_FIELD = "shopping_edit_field"
}

/** Onglet Courses (design §11.6). */
@Composable
fun ShoppingScreen(
    modifier: Modifier = Modifier,
    onOpenPlanning: () -> Unit = {},
    viewModel: ShoppingViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<RecipeId>()) }
    var editing by remember { mutableStateOf<ShoppingItem?>(null) }
    var orderingAisles by rememberSaveable { mutableStateOf(false) }
    var confirmingClear by rememberSaveable { mutableStateOf(false) }
    val userPrices by viewModel.userPrices.collectAsStateWithLifecycle()
    val priceAdjust by viewModel.priceAdjust.collectAsStateWithLifecycle()
    val cost = remember(state.sections, userPrices, priceAdjust) {
        viewModel.estimate(state.sections.flatMap { it.items }, userPrices, priceAdjust)
    }
    val itemPrices = remember(state.sections, userPrices, priceAdjust) {
        viewModel.itemPrices(state.sections.flatMap { it.items }, userPrices, priceAdjust)
    }
    val aisles by viewModel.aisles.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }

    Scaffold(modifier = modifier, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LiveRefreshBox(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(ShoppingTestTags.LIST),
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Header(
                        toBuy = state.toBuyCount,
                        tidying = state.tidying,
                        onTidy = viewModel::tidyNow,
                        onAisles = { orderingAisles = true },
                        onPlanning = onOpenPlanning,
                        onAddRecipes = {
                            picked = emptySet()
                            picking = true
                        }
                    )
                }
                if (cost.estimated > 0) item(key = "cost") { ShoppingCostLine(cost) }
                if (state.tidying) item(key = "tidying") { TidyingBanner() }
                item { AddItemField(onAdd = viewModel::addItem) }

                if (state.isEmpty) {
                    item {
                        EmptyState(
                            icon = Icons.Outlined.ShoppingCart,
                            title = stringResource(R.string.shopping_empty),
                            message = stringResource(R.string.shopping_empty_detail),
                            modifier = Modifier.fillMaxWidth().padding(top = 48.dp).testTag(ShoppingTestTags.EMPTY)
                        ) {
                            PrimaryButton(
                                stringResource(R.string.shopping_add_recipes),
                                onClick = {
                                    picked = emptySet()
                                    picking = true
                                },
                                icon = Icons.AutoMirrored.Rounded.PlaylistAdd
                            )
                        }
                    }
                }

                state.sections.forEach { section ->
                    item(key = "aisle-${section.aisle}") {
                        SectionLabel(
                            stringResource(section.aisle.label),
                            modifier = Modifier.padding(top = 14.dp, bottom = 2.dp)
                        )
                    }
                    items(section.items, key = { it.id.toString() }) { item ->
                        ItemRow(
                            item,
                            price = itemPrices[item.id],
                            onToggle = { viewModel.toggle(item) },
                            onEdit = { editing = item },
                            onDelete = { viewModel.delete(item) }
                        )
                    }
                }

                if (state.checked.isNotEmpty()) {
                    item(key = "checked-header") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionLabel(
                                stringResource(R.string.shopping_in_basket, state.checked.size),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = viewModel::clearChecked,
                                modifier = Modifier.testTag(ShoppingTestTags.CLEAR_CHECKED)
                            ) { Text(stringResource(R.string.remove)) }
                        }
                    }
                    items(state.checked, key = { it.id.toString() }) { item ->
                        ItemRow(
                            item,
                            onToggle = { viewModel.toggle(item) },
                            onEdit = { editing = item },
                            onDelete = { viewModel.delete(item) }
                        )
                    }
                }
                if (state.toBuyCount > 0) {
                    item(key = "share") {
                        TextButton(
                            onClick = {
                                val title = context.getString(R.string.shopping_title)
                                val sections = state.sections.map { context.getString(it.aisle.label) to it.items }
                                PlainTextShare.shopping(title, sections)?.let { text ->
                                    PlainTextShare.send(
                                        context,
                                        text,
                                        title,
                                        context.getString(R.string.shopping_share)
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag(ShoppingTestTags.SHARE)
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.shopping_share))
                        }
                    }
                }
                if (!state.isEmpty) {
                    item(key = "clear_all") {
                        TextButton(
                            onClick = { confirmingClear = true },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag(ShoppingTestTags.CLEAR_ALL)
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.shopping_clear_all))
                        }
                    }
                }
                // Sous la liste : estimation d'après des moyennes nationales, variable selon le lieu.
                if (cost.estimated > 0) {
                    item(key = "price_disclaimer") { PriceDisclaimer(Modifier.padding(top = 8.dp, bottom = 16.dp)) }
                }
            }
        }
    }

    if (confirmingClear) {
        val count = state.toBuyCount + state.checked.size
        val detail = if (state.list?.householdId != null) {
            R.plurals.shopping_clear_all_family
        } else {
            R.plurals.shopping_clear_all_detail
        }
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text(stringResource(R.string.shopping_clear_all_title)) },
            text = { Text(pluralStringResource(detail, count, count)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearAll()
                    confirmingClear = false
                }) { Text(stringResource(R.string.shopping_clear_all_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (orderingAisles) {
        AisleOrderSheet(
            order = aisles,
            onMove = viewModel::moveAisle,
            onReset = viewModel::resetAisles,
            onDismiss = { orderingAisles = false }
        )
    }

    editing?.let { item ->
        EditItemDialog(
            item = item,
            onConfirm = { text ->
                viewModel.edit(item, text)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }

    if (picking) {
        RecipePickerSheet(
            title = stringResource(R.string.shopping_add_recipes),
            recipes = state.library,
            selected = picked,
            onToggle = { recipe -> picked = if (recipe.id in picked) picked - recipe.id else picked + recipe.id },
            onDismiss = { picking = false },
            confirmLabel = when (picked.size) {
                0 -> stringResource(R.string.shopping_pick_recipes)
                else -> pluralStringResource(R.plurals.shopping_add_n_recipes, picked.size, picked.size)
            },
            onConfirm = {
                viewModel.addRecipes(picked)
                picking = false
            }
        )
    }
}

@Composable
private fun Header(
    toBuy: Int,
    tidying: Boolean,
    onTidy: () -> Unit,
    onAisles: () -> Unit,
    onPlanning: () -> Unit,
    onAddRecipes: () -> Unit
) {
    // En-tête en deux lignes (refonte 2026-12-13), comme l'accueil : le compte et les actions en haut,
    // le titre en grand dessous (les quatre boutons ne serrent plus le titre).
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when (toBuy) {
                    0 -> stringResource(R.string.shopping_nothing_to_buy)
                    else -> pluralStringResource(R.plurals.shopping_to_buy, toBuy, toBuy)
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            HeaderActions(toBuy, tidying, onTidy, onAisles, onPlanning, onAddRecipes)
        }
        Text(
            stringResource(R.string.shopping_title),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.semantics { heading() }
        )
    }
}

@Composable
private fun HeaderActions(
    toBuy: Int,
    tidying: Boolean,
    onTidy: () -> Unit,
    onAisles: () -> Unit,
    onPlanning: () -> Unit,
    onAddRecipes: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (toBuy >= 2) {
            CircleIconButton(
                Icons.Rounded.AutoAwesome,
                contentDescription = stringResource(R.string.shopping_tidy),
                onClick = { if (!tidying) onTidy() },
                modifier = Modifier.testTag(ShoppingTestTags.TIDY)
            )
        }
        CircleIconButton(
            Icons.Rounded.SwapVert,
            contentDescription = stringResource(R.string.aisle_order_title),
            onClick = onAisles
        )
        CircleIconButton(
            Icons.Outlined.CalendarMonth,
            contentDescription = stringResource(R.string.planning_title),
            onClick = onPlanning
        )
        CircleIconButton(
            Icons.AutoMirrored.Rounded.PlaylistAdd,
            contentDescription = stringResource(R.string.shopping_add_recipes),
            onClick = onAddRecipes,
            modifier = Modifier.testTag(ShoppingTestTags.ADD_RECIPES)
        )
    }
}

@Composable
private fun AddItemField(onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) {
            onAdd(text)
            text = ""
        }
    }
    TextField(
        value = text,
        onValueChange = { text = it },
        placeholder = { Text(stringResource(R.string.shopping_add_item)) },
        singleLine = true,
        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        trailingIcon = if (text.isNotBlank()) {
            { TextButton(onClick = submit) { Text(stringResource(R.string.add)) } }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .testTag(ShoppingTestTags.ADD_FIELD)
    )
}

/** Modifier un article (appui long) : une seule saisie, relue comme un ajout à la main. */
@Composable
private fun EditItemDialog(item: ShoppingItem, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val initial = EditShoppingItem.editText(item)
    var text by rememberSaveable(item.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, selection = TextRange(initial.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val submit = { if (text.text.isNotBlank()) onConfirm(text.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shopping_edit_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                supportingText = { Text(stringResource(R.string.shopping_edit_hint)) },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(ShoppingTestTags.EDIT_FIELD)
            )
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = text.text.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun ItemRow(
    item: ShoppingItem,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    price: Double? = null
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val quantity = QuantityFormatter.format(item.quantity, item.unit, UnitSystem.METRIC)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (item.isChecked) colors.surfaceContainerLow else colors.surfaceContainerLowest
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    onClick = onToggle,
                    onLongClickLabel = stringResource(R.string.shopping_edit_action),
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEdit()
                    }
                )
                .padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = item.isChecked, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.isChecked) colors.onSurfaceVariant else colors.onSurface,
                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                item.note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Prix estimé de l'article (moyenne nationale), 2026-12-07.
                price?.let {
                    Text(
                        stringResource(R.string.price_total, formatEuro(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
            if (quantity.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (item.isChecked) colors.surfaceContainer else colors.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        quantity,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (item.isChecked) colors.onSurfaceVariant else colors.onPrimaryContainer
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.delete_item, item.name),
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** Bandeau pendant le rangement par l'IA : étincelles qui pulsent et barre de progression. */
@Composable
private fun TidyingBanner() {
    val colors = MaterialTheme.colorScheme
    val pulse by rememberInfiniteTransition(label = "tidy").animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 700), RepeatMode.Reverse),
        label = "tidy_pulse"
    )
    Surface(shape = RoundedCornerShape(16.dp), color = colors.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.onSecondaryContainer,
                    modifier = Modifier.size(22.dp).graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                )
                Text(
                    stringResource(R.string.shopping_tidying),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSecondaryContainer
                )
            }
            LinearProgressIndicator(
                color = colors.onSecondaryContainer,
                trackColor = colors.secondaryContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
            )
        }
    }
}
