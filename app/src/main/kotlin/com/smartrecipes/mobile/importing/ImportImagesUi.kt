package com.smartrecipes.mobile.importing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ImportImagesTestTags {
    const val FIELD = "import_images"
    const val THUMB = "import_image_thumb"
}

private val ThumbWidth = 96.dp
private val ThumbHeight = 128.dp
private val ThumbShape = RoundedCornerShape(14.dp)
private val AddGap = 8.dp

/** Miniature d'une image d'import, décodée hors du fil principal. */
@Composable
fun ImportImageThumbnail(path: String, modifier: Modifier = Modifier, maxPx: Int = 360) {
    val bitmap by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { ImportImageStore.thumbnail(path, maxPx) }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Images d'un import photo / captures d'écran : vignettes numérotées dans l'ordre de lecture (×
 * pour retirer), vignettes d'attente pendant la réduction, puis « Photo » et « Galerie » tant
 * qu'il reste de la place. Sans image : invitation à en ajouter.
 */
@Composable
fun ImportImagesField(
    images: List<String>,
    preparing: Int,
    slots: Int,
    onTakePhoto: () -> Unit,
    onPickImages: () -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.testTag(ImportImagesTestTags.FIELD), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (images.isEmpty() && preparing == 0) {
            EmptyImages(onTakePhoto = onTakePhoto, onPickImages = onPickImages)
            return@Column
        }
        Text(
            stringResource(R.string.import_images_count, images.size + preparing, ImageSizing.MAX_IMAGES),
            style = MaterialTheme.typography.titleSmall
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            images.forEachIndexed { index, path ->
                Thumb(path = path, number = index + 1, onRemove = { onRemove(path) })
            }
            repeat(preparing) { PreparingThumb() }
            if (slots > 0) {
                // Les deux ajouts empilés tiennent dans la largeur d'une vignette.
                Column(verticalArrangement = Arrangement.spacedBy(AddGap)) {
                    AddTile(Icons.Outlined.CameraAlt, stringResource(R.string.photo), onTakePhoto)
                    AddTile(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.gallery), onPickImages)
                }
            }
        }
    }
}

@Composable
private fun Thumb(path: String, number: Int, onRemove: () -> Unit) {
    Box(Modifier.size(ThumbWidth, ThumbHeight).testTag(ImportImagesTestTags.THUMB)) {
        ImportImageThumbnail(
            path,
            Modifier
                .fillMaxSize()
                .clip(ThumbShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, ThumbShape)
        )
        Badge("$number", Modifier.align(Alignment.BottomStart).padding(6.dp))
        Surface(
            onClick = onRemove,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.75f),
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp)
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.import_remove_image, number),
                modifier = Modifier.padding(5.dp)
            )
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun PreparingThumb() {
    Box(
        Modifier
            .size(ThumbWidth, ThumbHeight)
            .clip(ThumbShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun AddTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ThumbShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(ThumbWidth, (ThumbHeight - AddGap) / 2)
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EmptyImages(onTakePhoto: () -> Unit, onPickImages: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(18.dp))
            .background(colors.surfaceContainerLowest)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            stringResource(R.string.import_images_empty),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EmptyAction(Icons.Outlined.CameraAlt, stringResource(R.string.photo_take), onTakePhoto)
            EmptyAction(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.gallery), onPickImages)
        }
    }
}

@Composable
private fun EmptyAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}
