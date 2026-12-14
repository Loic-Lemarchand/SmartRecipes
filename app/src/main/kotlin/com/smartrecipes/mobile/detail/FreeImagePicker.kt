package com.smartrecipes.mobile.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.FreeImage
import com.smartrecipes.mobile.ui.components.ScreenPadding

/**
 * Choix d'une photo libre de droits (CC0, domaine public) pour la recette : recherche préremplie
 * d'après le titre (mots anglais, l'index d'Openverse étant surtout anglais), grille de miniatures,
 * puis confirmation avec l'auteur et la licence de la photo choisie.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeImagePickerSheet(
    state: FreeImagesUi,
    thumbnail: suspend (FreeImage) -> ImageBitmap?,
    onSearch: (String) -> Unit,
    onPick: (FreeImage) -> Unit,
    onMore: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var selected by remember(state.query) { mutableStateOf<FreeImage?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(horizontal = ScreenPadding).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(stringResource(R.string.free_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.free_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            SearchField(state.query, onSearch)
            Box(Modifier.fillMaxWidth().height(GRID_HEIGHT), contentAlignment = Alignment.Center) {
                when (state) {
                    is FreeImagesUi.Loading -> CircularProgressIndicator()
                    is FreeImagesUi.Failed -> Notice(
                        stringResource(R.string.free_failed),
                        action = stringResource(R.string.retry)
                    ) { onSearch(state.query) }
                    is FreeImagesUi.Ready -> if (state.images.isEmpty()) {
                        Notice(
                            stringResource(R.string.free_none, state.query)
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(state.images, key = { it.id }) { image ->
                                FreeImageTile(image, image == selected, thumbnail) { selected = image }
                            }
                            if (!state.endReached) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (state.loadingMore) {
                                            CircularProgressIndicator(Modifier.padding(8.dp))
                                        } else {
                                            TextButton(onClick = onMore) { Text(stringResource(R.string.free_more)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            selected?.let { image ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        credit(image),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onPick(image) }) { Text(stringResource(R.string.free_use)) }
                }
            }
        }
    }
}

@Composable
private fun SearchField(initial: String, onSearch: (String) -> Unit) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        label = { Text(stringResource(R.string.free_search_label)) },
        trailingIcon = {
            IconButton(onClick = {
                onSearch(text)
            }) { Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search)) }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch(text) }),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun FreeImageTile(
    image: FreeImage,
    selected: Boolean,
    thumbnail: suspend (FreeImage) -> ImageBitmap?,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val bitmap by produceState<ImageBitmap?>(null, image.id) { value = thumbnail(image) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .then(if (selected) Modifier.border(BorderStroke(3.dp, colors.primary), shape) else Modifier)
            .clickable(onClick = onClick)
    ) {
        bitmap?.let {
            Image(
                it,
                contentDescription = image.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (selected) {
            Surface(shape = RoundedCornerShape(50), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.free_selected),
                    tint = colors.primary
                )
            }
        }
    }
}

@Composable
private fun Notice(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        action?.let { TextButton(onClick = onAction) { Text(it) } }
    }
}

/**
 * « par Roland · flickr · CC0 » : attribution facultative pour CC0 et le domaine public (affichée par
 * courtoisie), obligatoire pour les photos Wikipédia en CC BY / BY-SA (« par Ludovic Péron ·
 * Wikimedia Commons · CC BY-SA 3.0 »).
 */
@Composable
private fun credit(image: FreeImage): String = listOfNotNull(
    image.creator?.let { stringResource(R.string.free_by, it) },
    image.provider,
    when (image.license) {
        "cc0" -> "CC0"
        "pdm" -> stringResource(R.string.free_public_domain)
        else -> image.license
    }
).joinToString(" · ")

private const val COLUMNS = 3
private val GRID_HEIGHT = 360.dp
