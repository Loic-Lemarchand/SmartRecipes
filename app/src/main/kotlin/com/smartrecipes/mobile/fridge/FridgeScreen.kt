package com.smartrecipes.mobile.fridge

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.safety.AiResultKind
import com.smartrecipes.mobile.safety.ReportAiButton
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.components.asString

private val ChipIconSize = 16.dp

/**
 * « Mon frigo » (design §11.2) : quelles recettes faire avec ce que j'ai ? En mode IA avancée, une
 * photo du frigo ou des placards remplit la liste, et l'IA invente une recette si rien ne convient.
 */
@Composable
fun FridgeScreen(
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FridgeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), viewModel::onCaptureResult)
    val gallery = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(FridgeViewModel.MAX_PHOTOS)
    ) { uris -> viewModel.scan(uris) }
    val takePhoto: () -> Unit = {
        try {
            camera.launch(viewModel.newCaptureUri())
        } catch (_: ActivityNotFoundException) {
            viewModel.onCameraUnavailable()
        }
    }
    val pickPhotos: () -> Unit = {
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Box(modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.imePadding(),
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                ScreenHeader(
                    title = stringResource(R.string.fridge_title),
                    subtitle = stringResource(R.string.fridge_subtitle),
                    onBack = onBack,
                    modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
                ) {
                    if (state.heavyAi && state.entries.isNotEmpty()) {
                        IconButton(onClick = takePhoto, enabled = !state.scanning) {
                            Icon(Icons.Outlined.CameraAlt, contentDescription = stringResource(R.string.fridge_photo))
                        }
                        // Ajouter des aliments depuis la galerie, aussi quand la liste en contient déjà.
                        IconButton(onClick = pickPhotos, enabled = !state.scanning) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = stringResource(R.string.gallery))
                        }
                    }
                    if (state.entries.isNotEmpty()) {
                        TextButton(
                            onClick = viewModel::clear
                        ) { Text(stringResource(R.string.fridge_clear)) }
                    }
                }
            }
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.heavyAi && state.entries.isEmpty()) {
                    item {
                        PhotoCard(
                            scanning = state.scanning,
                            onTakePhoto = takePhoto,
                            onPick = pickPhotos,
                            onExample = viewModel::scanExample.takeIf { viewModel.exampleAvailable }
                        )
                    }
                }
                state.scanResult?.let { result ->
                    item {
                        ScanResultCard(
                            result,
                            viewModel::dismissScanResult,
                            onTakePhoto = takePhoto,
                            onPick = pickPhotos
                        )
                    }
                }
                item { InputField(state, viewModel) }
                if (state.suggestions.isNotEmpty()) item { Suggestions(state.suggestions, viewModel) }
                if (state.entries.isNotEmpty()) {
                    item {
                        EntryChips(state, onEdit = { editing = it }, onRemove = viewModel::remove)
                    }
                }
                when {
                    state.entries.isEmpty() -> item {
                        EmptyState(
                            icon = Icons.Outlined.Kitchen,
                            title = stringResource(R.string.fridge_empty),
                            message = stringResource(R.string.fridge_empty_detail),
                            modifier = Modifier.padding(top = 16.dp)
                        )
                    }
                    else -> {
                        // Rien ne convient vraiment dans la bibliothèque : l'invention passe en premier.
                        if (state.heavyAi && state.shouldSuggestGenerating) {
                            item { GenerateCard(state, viewModel, prominent = true) }
                        }
                        if (state.results.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.fridge_no_match),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            item {
                                SectionLabel(
                                    "${state.results.size} recette(s) possible(s)",
                                    Modifier.padding(top = 8.dp)
                                )
                            }
                            items(state.results, key = { it.recipe.id.toString() }) { result ->
                                FridgeCard(
                                    result = result,
                                    onOpen = { onOpenRecipe(result.recipe.id.toString()) },
                                    onAddMissing = { viewModel.addMissingToShopping(result) }
                                )
                            }
                        }
                        if (state.heavyAi && !state.shouldSuggestGenerating) {
                            item { GenerateCard(state, viewModel, prominent = false) }
                        }
                    }
                }
            }
        }

        // Analyse de la photo : voile et animation bien visibles tant que l'IA travaille.
        if (state.scanning) ScanningOverlay(state.scanPreview)
    }

    editing?.let { entry ->
        EditEntryDialog(
            entry = entry,
            uncertain = state.isUncertain(entry),
            onDismiss = { editing = null },
            onSave = {
                viewModel.rename(entry, it)
                editing = null
            },
            onConfirm = {
                viewModel.confirm(entry)
                editing = null
            },
            onRemove = {
                viewModel.remove(entry)
                editing = null
            }
        )
    }
}

@Composable
private fun PhotoCard(scanning: Boolean, onTakePhoto: () -> Unit, onPick: () -> Unit, onExample: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = colors.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.onPrimaryContainer)
                Text(
                    stringResource(R.string.fridge_photo_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onPrimaryContainer
                )
            }
            Text(
                stringResource(R.string.fridge_photo_detail),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onPrimaryContainer
            )
            if (!scanning) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        stringResource(R.string.photo),
                        onClick = onTakePhoto,
                        icon = Icons.Outlined.CameraAlt,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryButton(stringResource(R.string.gallery), onClick = onPick, modifier = Modifier.weight(1f))
                }
                // Photo d'exemple fournie avec l'application : essayer l'analyse sans photographier son frigo.
                onExample?.let { example ->
                    TextButton(onClick = example) { Text(stringResource(R.string.fridge_try_example)) }
                }
            }
        }
    }
}

/** Résultat de l'analyse d'une photo, gardé à l'écran (et « Réessayer » si elle a échoué). */
@Composable
private fun ScanResultCard(result: ScanResult, onDismiss: () -> Unit, onTakePhoto: () -> Unit, onPick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (result.error) colors.errorContainer else colors.secondaryContainer
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, bottom = 8.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (result.error) Icons.Rounded.ErrorOutline else Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (result.error) colors.onErrorContainer else colors.onSecondaryContainer
                )
                Text(
                    result.text.asString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (result.error) colors.onErrorContainer else colors.onSecondaryContainer,
                    modifier = Modifier.weight(1f).padding(start = 10.dp, top = 6.dp)
                )
                IconButton(
                    onClick = onDismiss
                ) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close)) }
            }
            if (result.error) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onTakePhoto) { Text(stringResource(R.string.fridge_retake)) }
                    TextButton(onClick = onPick) { Text(stringResource(R.string.gallery)) }
                }
            }
        }
    }
}

/** Voile pendant l'analyse : la photo balayée par une ligne lumineuse, et l'IA qui travaille. */
@Composable
private fun ScanningOverlay(preview: ImageBitmap?) {
    val transition = rememberInfiniteTransition(label = "scan")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SCAN_MILLIS, easing = LinearEasing), RepeatMode.Reverse),
        label = "scan_line"
    )
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        Surface(shape = RoundedCornerShape(24.dp), color = colors.surface, modifier = Modifier.padding(24.dp)) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (preview != null) {
                    Box(Modifier.size(width = 240.dp, height = 180.dp).clip(RoundedCornerShape(16.dp))) {
                        Image(
                            preview,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            val y = size.height * sweep
                            drawRect(
                                brush = Brush.verticalGradient(
                                    listOf(Color.Transparent, colors.primary.copy(alpha = 0.55f), Color.Transparent),
                                    startY = y - SCAN_BAND_PX,
                                    endY = y + SCAN_BAND_PX
                                )
                            )
                            drawLine(colors.primary, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
                        }
                    }
                }
                AiThinking(
                    listOf(
                        stringResource(R.string.fridge_scanning_1),
                        stringResource(R.string.fridge_scanning_2),
                        stringResource(R.string.fridge_scanning_3),
                        stringResource(R.string.fridge_scanning_4)
                    )
                )
            }
        }
    }
}

private const val SCAN_MILLIS = 1_600
private const val SCAN_BAND_PX = 60f

@Composable
private fun InputField(state: FridgeUiState, viewModel: FridgeViewModel) {
    OutlinedTextField(
        value = state.input,
        onValueChange = viewModel::onInput,
        placeholder = { Text(stringResource(R.string.fridge_input_placeholder)) },
        singleLine = true,
        trailingIcon = {
            if (state.input.isNotBlank()) {
                TextButton(
                    onClick = viewModel::submitInput
                ) { Text(stringResource(R.string.add)) }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.submitInput() }),
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(suggestions: List<String>, viewModel: FridgeViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        suggestions.forEach { suggestion ->
            AssistChip(
                onClick = {
                    viewModel.add(suggestion)
                    viewModel.onInput("")
                },
                label = { Text(suggestion) },
                leadingIcon = {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(ChipIconSize)
                    )
                }
            )
        }
    }
}

/** Aliments en puces : toucher pour corriger ; ceux vus de travers sur la photo sont « à vérifier ». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryChips(state: FridgeUiState, onEdit: (String) -> Unit, onRemove: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.uncertain.isNotEmpty()) {
            Text(
                stringResource(R.string.fridge_uncertain_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            state.entries.forEach { entry ->
                val doubtful = state.isUncertain(entry)
                InputChip(
                    selected = !doubtful,
                    onClick = { onEdit(entry) },
                    label = { Text(if (doubtful) "$entry ?" else entry) },
                    colors = if (doubtful) {
                        InputChipDefaults.inputChipColors(
                            containerColor = colors.tertiaryContainer,
                            labelColor = colors.onTertiaryContainer
                        )
                    } else {
                        InputChipDefaults.inputChipColors()
                    },
                    trailingIcon = {
                        IconButton(onClick = { onRemove(entry) }, modifier = Modifier.size(24.dp)) {
                            Icon(
                                Icons.Rounded.Close,
                                stringResource(R.string.remove_item, entry),
                                modifier = Modifier.size(ChipIconSize)
                            )
                        }
                    }
                )
            }
        }
        // Aliments lus sur la photo par l'IA : résultat signalable.
        if (state.scanResult != null || state.uncertain.isNotEmpty()) {
            ReportAiButton(AiResultKind.FRIDGE, excerpt = state.entries.joinToString(", "))
        }
    }
}

@Composable
private fun EditEntryDialog(
    entry: String,
    uncertain: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onConfirm: () -> Unit,
    onRemove: () -> Unit
) {
    var text by remember(entry) { mutableStateOf(entry) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (uncertain) R.string.fridge_to_check else R.string.fridge_fix)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text) })
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.trim() == entry && uncertain) onConfirm() else onSave(text) }) {
                Text(stringResource(if (uncertain && text.trim() == entry) R.string.fridge_ok else R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onRemove) { Text(stringResource(R.string.remove)) } }
    )
}

/** Mode IA avancée : inventer une recette avec ce qu'il y a (cuite en arrière-plan). */
@Composable
private fun GenerateCard(state: FridgeUiState, viewModel: FridgeViewModel, prominent: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (prominent) colors.secondaryContainer else colors.surfaceContainerLowest,
        border = if (prominent) null else BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.primary)
                Text(
                    stringResource(if (prominent) R.string.fridge_invent_prominent else R.string.fridge_invent_other),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                stringResource(R.string.fridge_invent_detail),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { viewModel.setServings(state.servings - 1) }) {
                    Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.detail_fewer_servings))
                }
                Text(
                    pluralStringResource(R.plurals.servings_short, state.servings, state.servings),
                    style = MaterialTheme.typography.labelLarge
                )
                IconButton(onClick = { viewModel.setServings(state.servings + 1) }) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.detail_more_servings))
                }
                PrimaryButton(
                    stringResource(R.string.fridge_invent),
                    onClick = viewModel::generate,
                    loading = state.generating,
                    icon = Icons.Rounded.AutoAwesome,
                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun FridgeCard(result: FridgeResult, onOpen: () -> Unit, onAddMissing: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val progress = if (result.total == 0) 0f else result.match.matchedCount / result.total.toFloat()
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RecipeThumb(
                    seed = result.recipe.id.toString(),
                    modifier = Modifier.size(60.dp),
                    iconSize = 24.dp,
                    cornerRadius = 12.dp,
                    imagePath = result.recipe.thumbPath ?: result.recipe.imagePath
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        result.recipe.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        pluralStringResource(
                            R.plurals.fridge_matched,
                            result.total,
                            result.match.matchedCount,
                            result.total
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }
            if (result.missingNames.isEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = colors.primary, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.fridge_have_all),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary
                    )
                }
            } else {
                Text(
                    stringResource(R.string.fridge_missing, result.missingNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = onAddMissing, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(Icons.Rounded.AddShoppingCart, null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.fridge_add_missing), modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}
