package com.smartrecipes.mobile.importing

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiQuotaLine
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.mobile.ui.components.springyClickable

object ImportTestTags {
    const val TEXT = "import_text"
    const val URL = "import_url"
    const val CLIPBOARD_BANNER = "import_clipboard_banner"
    const val SUBMIT = "import_submit"
    const val ERROR = "import_error"
}

/**
 * Importer une recette (design §10.1) : texte collé, lien web, photos (appareil photo) ou captures
 * d'écran (sélecteur de photos, sans permission). Les images sont réduites sur l'appareil puis lues
 * par l'IA en arrière-plan.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportScreen(
    onCookingStarted: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenRecipeFile: () -> Unit = {},
    viewModel: ImportViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = runCatching {
            clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
        viewModel.onClipboardRead(text)
    }

    // Une seule demande, au premier lancement : la notification « recette prête » en arrière-plan.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.submit()
    }
    val startCooking = {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            notificationPermission.launch(
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            viewModel.submit()
        }
    }

    // Appareil photo (application système, sans permission) et sélecteur de photos du système.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        viewModel.onCaptureResult(taken)
    }
    val gallery = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ImageSizing.MAX_IMAGES)
    ) { uris -> viewModel.addImages(uris) }
    val takePhoto: () -> Unit = {
        try {
            camera.launch(viewModel.newCaptureUri())
        } catch (_: ActivityNotFoundException) {
            viewModel.onCameraUnavailable()
        }
    }
    val pickImages: () -> Unit = {
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    // Fichier `.smartrecipes` : type inconnu des stockages (souvent application/octet-stream), d'où « tout fichier ».
    val recipeFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openRecipeFile(uri)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.addVideo(uri)
    }
    val pickVideo: () -> Unit = {
        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }
    val aiQuota by viewModel.aiQuota.collectAsStateWithLifecycle()
    val pickRecipeFile: () -> Unit = {
        try {
            recipeFile.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            // Aucun sélecteur de fichiers : rien à faire.
        }
    }

    LaunchedEffect(state.cookingStarted) {
        if (state.cookingStarted) {
            viewModel.consumeNavigation()
            onCookingStarted()
        }
    }
    LaunchedEffect(state.fileReady) {
        if (state.fileReady) {
            viewModel.consumeNavigation()
            onOpenRecipeFile()
        }
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.import_recipe),
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            ) {
                CircleIconButton(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    onClick = onBack
                )
            }
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(horizontal = ScreenPadding, vertical = 14.dp)) {
                // Limite gratuite du jour, visible avant d'être atteinte.
                AiQuotaLine(aiQuota, viewModel.today(), Modifier.padding(bottom = 6.dp))
                PrimaryButton(
                    stringResource(R.string.import_start),
                    onClick = startCooking,
                    enabled = state.canImport,
                    loading = state.importing,
                    icon = Icons.Rounded.AutoAwesome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ImportTestTags.SUBMIT)
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Clavier ouvert (texte ou lien en cours de saisie) : les sources s'effacent, le champ et
            // « Lancer la cuisson » restent visibles au-dessus du clavier.
            if (!WindowInsets.isImeVisible) {
                SourceTiles(
                    selected = state.source,
                    onSelect = viewModel::onSourceSelected,
                    onTakePhoto = takePhoto,
                    onPickImages = pickImages
                )
                SourceTile(
                    Icons.Outlined.FileOpen,
                    stringResource(if (state.readingFile) R.string.import_reading_file else R.string.import_file),
                    stringResource(R.string.import_file_detail),
                    selected = false,
                    onClick = pickRecipeFile.takeUnless { state.readingFile },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            state.clipboardLink?.let { link ->
                ClipboardBanner(
                    link = link,
                    onAccept = viewModel::acceptClipboardLink,
                    onDismiss = viewModel::dismissClipboardLink
                )
            }

            when (state.source) {
                ImportSource.TEXT -> TextSourceField(state.text, viewModel::onTextChanged)
                ImportSource.LINK -> LinkSourceField(state.url, state.urlValid, viewModel::onUrlChanged)
                ImportSource.IMAGES -> ImportImagesField(
                    images = state.images,
                    preparing = state.preparingImages,
                    slots = state.imageSlots,
                    onTakePhoto = takePhoto,
                    onPickImages = pickImages,
                    onRemove = viewModel::removeImage
                )
            }
            if (state.source == ImportSource.IMAGES && state.imageSlots > 0) {
                TextButton(onClick = pickVideo) { Text(stringResource(R.string.import_pick_video)) }
            }
            if (state.source == ImportSource.IMAGES && state.images.size >= 2) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(state.onePerPhoto, role = Role.Switch, onValueChange = viewModel::setOnePerPhoto),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.import_one_per_photo), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.import_one_per_photo_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = state.onePerPhoto, onCheckedChange = null)
                }
            }

            if (state.source == ImportSource.TEXT && state.textTooLong) {
                Text(
                    stringResource(R.string.import_text_too_long, state.text.trim().length, ImportUiState.MAX_TEXT),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            state.errorMessage?.let {
                Text(
                    it.asString(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(ImportTestTags.ERROR)
                )
            }
            Text(
                when (state.source) {
                    ImportSource.TEXT ->
                        stringResource(R.string.import_hint_text, ImportUiState.MIN_TEXT)
                    ImportSource.LINK ->
                        stringResource(R.string.import_hint_link)
                    ImportSource.IMAGES ->
                        stringResource(R.string.import_hint_images, ImageSizing.MAX_IMAGES)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SourceTiles(
    selected: ImportSource,
    onSelect: (ImportSource) -> Unit,
    onTakePhoto: () -> Unit,
    onPickImages: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SourceTile(
                Icons.AutoMirrored.Rounded.Notes,
                stringResource(R.string.import_source_text),
                stringResource(R.string.import_source_text_detail),
                selected = selected == ImportSource.TEXT,
                onClick = { onSelect(ImportSource.TEXT) },
                modifier = Modifier.weight(1f)
            )
            SourceTile(
                Icons.Outlined.Language,
                stringResource(R.string.import_source_link),
                stringResource(R.string.import_source_link_detail),
                selected = selected == ImportSource.LINK,
                onClick = { onSelect(ImportSource.LINK) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SourceTile(
                Icons.Outlined.CameraAlt,
                stringResource(R.string.import_source_camera),
                stringResource(R.string.import_source_camera_detail),
                selected = selected == ImportSource.IMAGES,
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f)
            )
            SourceTile(
                Icons.Outlined.Image,
                stringResource(R.string.import_source_screenshots),
                stringResource(R.string.import_source_screenshots_detail, ImageSizing.MAX_IMAGES),
                selected = selected == ImportSource.IMAGES,
                onClick = onPickImages,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
)

@Composable
private fun TextSourceField(text: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.import_text_label)) },
        placeholder = { Text(stringResource(R.string.import_text_placeholder)) },
        shape = RoundedCornerShape(20.dp),
        colors = fieldColors(),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 200.dp)
            .testTag(ImportTestTags.TEXT),
        minLines = 8
    )
}

@Composable
private fun LinkSourceField(url: String, valid: Boolean, onChange: (String) -> Unit) {
    val showError = url.isNotBlank() && !valid
    OutlinedTextField(
        value = url,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.import_link_label)) },
        placeholder = { Text("https://…") },
        singleLine = true,
        isError = showError,
        supportingText = if (showError) {
            { Text(stringResource(R.string.import_link_invalid)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        shape = RoundedCornerShape(20.dp),
        colors = fieldColors(),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ImportTestTags.URL)
    )
}

/** Bandeau « Importer le lien copié ? » (EX-06). */
@Composable
private fun ClipboardBanner(link: String, onAccept: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.secondaryContainer)
            .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)
            .testTag(ImportTestTags.CLIPBOARD_BANNER),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = colors.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.import_clipboard_link),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSecondaryContainer
            )
            Text(
                link,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.no)) }
        TextButton(onClick = onAccept) { Text(stringResource(R.string.yes)) }
    }
}

/** Source d'import ; une source sans action ([onClick] nul) est affichée « Bientôt ». */
@Composable
private fun SourceTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier
            .height(116.dp)
            .then(if (onClick != null) Modifier.springyClickable(shape, onClick = onClick) else Modifier.clip(shape)),
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
        contentColor = when {
            selected -> colors.onPrimaryContainer
            onClick != null -> colors.onSurface
            else -> colors.onSurface.copy(alpha = 0.5f)
        },
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant)
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            // Icône dans une pastille (refonte 2026-12-13), basilic plein quand la source est choisie.
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) colors.primary else colors.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (selected) colors.onPrimary else colors.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
