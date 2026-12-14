package com.smartrecipes.mobile.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.ImageCodec
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.shared.data.export.ArchivedRecipe
import com.smartrecipes.shared.data.export.RecipeArchive
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Une recette du fichier dans l'aperçu. [duplicate] : déjà dans la bibliothèque (décochée). */
class FileRecipeRow(val index: Int, val recipe: ArchivedRecipe, val photo: ByteArray?, val duplicate: Boolean)

data class RecipeFileUiState(
    val loading: Boolean = true,
    /** Aucun fichier en attente (écran rouvert après l'import, application relancée). */
    val missing: Boolean = false,
    val fileName: String? = null,
    val rows: List<FileRecipeRow> = emptyList(),
    val checked: Set<Int> = emptySet(),
    val importing: Boolean = false,
    /** Import terminé : nombre de recettes ajoutées. */
    val imported: Int? = null,
    /** Au moins une recette importée a une photo (envoyée en arrière-plan). */
    val importedPhotos: Boolean = false
)

@HiltViewModel
class RecipeFileViewModel @Inject constructor(
    private val inbox: RecipeFileInbox,
    private val files: RecipeFiles
) : ViewModel() {

    private val _state = MutableStateFlow(RecipeFileUiState())
    val state: StateFlow<RecipeFileUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val file = inbox.file.value
            if (file == null) {
                _state.update { it.copy(loading = false, missing = true) }
                return@launch
            }
            val existing = files.libraryFingerprints()
            val rows = file.recipes.mapIndexed { index, shared ->
                val fingerprint = RecipeArchive.fingerprint(
                    shared.recipe.title,
                    shared.recipe.ingredients.map { it.name }
                )
                FileRecipeRow(index, shared.recipe, shared.photo, duplicate = fingerprint in existing)
            }
            _state.update {
                it.copy(
                    loading = false,
                    fileName = file.name,
                    rows = rows,
                    checked = rows.filterNot { r -> r.duplicate }.map { r -> r.index }.toSet()
                )
            }
        }
    }

    fun toggle(index: Int) = _state.update { s ->
        s.copy(checked = if (index in s.checked) s.checked - index else s.checked + index)
    }

    fun toggleAll() = _state.update { s ->
        val all = s.rows.map { it.index }.toSet()
        s.copy(checked = if (s.checked.containsAll(all)) emptySet() else all)
    }

    fun import() {
        val s = _state.value
        val file = inbox.file.value ?: return
        if (s.importing || s.checked.isEmpty()) return
        _state.update { it.copy(importing = true) }
        viewModelScope.launch {
            val selected = s.checked.sorted().map { file.recipes[it] }
            val count = files.import(selected)
            inbox.clear()
            _state.update {
                it.copy(importing = false, imported = count, importedPhotos = selected.any { r -> r.photo != null })
            }
        }
    }
}

/**
 * Aperçu d'un fichier de recettes reçu : les recettes à ajouter, cochées (sauf celles déjà dans la
 * bibliothèque), puis « Ajouter ». Les recettes ajoutées sont privées, comme toutes les autres.
 */
@Composable
fun RecipeFileScreen(onBack: () -> Unit, onDone: () -> Unit, viewModel: RecipeFileViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val imported = state.imported
    Scaffold(
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.received_title),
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
            if (imported == null && state.rows.isNotEmpty()) {
                PrimaryButton(
                    when (state.checked.size) {
                        0 -> stringResource(R.string.shopping_pick_recipes)
                        else -> pluralStringResource(
                            R.plurals.shopping_add_n_recipes,
                            state.checked.size,
                            state.checked.size
                        )
                    },
                    onClick = viewModel::import,
                    enabled = state.checked.isNotEmpty(),
                    loading = state.importing,
                    icon = Icons.Rounded.Add,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = ScreenPadding, vertical = 14.dp)
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                imported != null -> Done(imported, state.importedPhotos, onDone)
                state.missing -> EmptyState(
                    icon = Icons.Outlined.FileOpen,
                    title = stringResource(R.string.received_none),
                    message = stringResource(R.string.received_none_detail),
                    modifier = Modifier.align(Alignment.Center)
                )
                !state.loading -> RecipeList(state, viewModel::toggle, viewModel::toggleAll)
            }
        }
    }
}

@Composable
private fun RecipeList(state: RecipeFileUiState, onToggle: (Int) -> Unit, onToggleAll: () -> Unit) {
    val duplicates = state.rows.count { it.duplicate }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.fileName?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    stringResource(R.string.received_hint) +
                        if (duplicates > 0) " " + stringResource(R.string.received_duplicates) else "",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (state.rows.size > 1) {
                    TextButton(onClick = onToggleAll, contentPadding = PaddingValues(0.dp)) {
                        Text(
                            stringResource(
                                if (state.checked.size == state.rows.size) R.string.uncheck_all else R.string.check_all
                            )
                        )
                    }
                }
            }
        }
        items(state.rows, key = { it.index }) { row ->
            FileRecipeItem(row, checked = row.index in state.checked, onToggle = { onToggle(row.index) })
        }
    }
}

@Composable
private fun FileRecipeItem(row: FileRecipeRow, checked: Boolean, onToggle: () -> Unit) {
    val r = row.recipe
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        PhotoThumb(row)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                details(r),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (row.duplicate) {
                Text(
                    stringResource(R.string.received_already),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

@Composable
private fun PhotoThumb(row: FileRecipeRow) {
    val bitmap by produceState<ImageBitmap?>(null, row.photo) {
        val bytes = row.photo ?: return@produceState
        value = withContext(Dispatchers.Default) { ImageCodec.decode(bytes, THUMB_PX)?.asImageBitmap() }
    }
    val image = bitmap
    if (image != null) {
        Image(
            image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
        )
    } else {
        RecipeThumb(
            seed = row.recipe.title,
            modifier = Modifier.size(56.dp),
            iconSize = 24.dp,
            cornerRadius = 12.dp
        )
    }
}

@Composable
private fun details(r: ArchivedRecipe): String {
    val minutes = r.totalTimeMin ?: listOfNotNull(r.prepTimeMin, r.cookTimeMin).takeIf { it.isNotEmpty() }?.sum()
    return listOfNotNull(
        pluralStringResource(R.plurals.ingredients_n, r.ingredients.size, r.ingredients.size),
        pluralStringResource(R.plurals.steps_n, r.steps.size, r.steps.size),
        minutes?.let { formatDuration(it) }
    ).joinToString(" · ")
}

@Composable
private fun Done(count: Int, photos: Boolean, onDone: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
    ) {
        Icon(
            Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp)
        )
        Text(
            pluralStringResource(R.plurals.received_added, count, count),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Text(
            listOfNotNull(
                stringResource(if (count == 1) R.string.received_in_library_one else R.string.received_in_library_many),
                stringResource(
                    if (count == 1) R.string.received_photo_coming_one else R.string.received_photo_coming_many
                )
                    .takeIf { photos }
            ).joinToString(" "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        PrimaryButton(stringResource(R.string.received_see), onClick = onDone, modifier = Modifier.fillMaxWidth())
    }
}

private const val THUMB_PX = 240
