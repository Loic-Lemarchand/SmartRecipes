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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding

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
                title = "Importer une recette",
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            ) {
                CircleIconButton(Icons.Rounded.Close, contentDescription = "Fermer", onClick = onBack)
            }
        },
        bottomBar = {
            PrimaryButton(
                "Lancer la cuisson",
                onClick = startCooking,
                enabled = state.canImport,
                loading = state.importing,
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = ScreenPadding, vertical = 14.dp)
                    .testTag(ImportTestTags.SUBMIT)
            )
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
                    if (state.readingFile) "Lecture du fichier…" else "Fichier de recettes",
                    "Reçu d’un proche (.smartrecipes) : sans IA, avec les photos",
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

            if (state.source == ImportSource.TEXT && state.textTooLong) {
                Text(
                    "Texte trop long : ${state.text.trim().length} caractères, " +
                        "${ImportUiState.MAX_TEXT} au maximum. Gardez le titre, les ingrédients et les étapes.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            state.errorMessage?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(ImportTestTags.ERROR)
                )
            }
            Text(
                when (state.source) {
                    ImportSource.TEXT ->
                        "La recette cuit en arrière-plan : l’IA en tire le titre, les ingrédients et les étapes, " +
                            "et vous êtes prévenu quand elle est prête (au moins ${ImportUiState.MIN_TEXT} caractères)."
                    ImportSource.LINK ->
                        "La recette cuit en arrière-plan : lue sur la page, ou par l’IA si le site ne la décrit pas. " +
                            "Vous êtes prévenu quand elle est prête."
                    ImportSource.IMAGES ->
                        "Jusqu’à ${ImageSizing.MAX_IMAGES} images, dans l’ordre de la recette : pages d’un livre, " +
                            "fiche manuscrite, captures successives d’un site ou d’une vidéo. L’IA les lit en " +
                            "arrière-plan et vous prévient quand la recette est prête."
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
                "Coller un texte",
                "Note, message, PDF",
                selected = selected == ImportSource.TEXT,
                onClick = { onSelect(ImportSource.TEXT) },
                modifier = Modifier.weight(1f)
            )
            SourceTile(
                Icons.Outlined.Language,
                "Lien web",
                "Blog, site de recettes",
                selected = selected == ImportSource.LINK,
                onClick = { onSelect(ImportSource.LINK) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SourceTile(
                Icons.Outlined.CameraAlt,
                "Prendre en photo",
                "Livre, fiche, écran",
                selected = selected == ImportSource.IMAGES,
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f)
            )
            SourceTile(
                Icons.Outlined.Image,
                "Captures d’écran",
                "Galerie, ${ImageSizing.MAX_IMAGES} au plus",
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
        label = { Text("Texte de la recette") },
        placeholder = { Text("Collez ici la recette : titre, ingrédients, étapes…") },
        shape = RoundedCornerShape(18.dp),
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
        label = { Text("Lien de la recette") },
        placeholder = { Text("https://…") },
        singleLine = true,
        isError = showError,
        supportingText = if (showError) {
            { Text("Le lien doit commencer par http:// ou https://") }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        shape = RoundedCornerShape(18.dp),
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
            .clip(RoundedCornerShape(18.dp))
            .background(colors.secondaryContainer)
            .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)
            .testTag(ImportTestTags.CLIPBOARD_BANNER),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = colors.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(
                "Importer le lien copié ?",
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
        TextButton(onClick = onDismiss) { Text("Non") }
        TextButton(onClick = onAccept) { Text("Oui") }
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
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = modifier
            .height(104.dp)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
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
            Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
