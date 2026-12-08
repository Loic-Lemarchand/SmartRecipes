package com.smartrecipes.mobile.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.library.LibraryTagRequest
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.usecase.collection.CreateCollection
import com.smartrecipes.shared.domain.usecase.collection.CreateCollectionWithRecipes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Étiquette touchée sur la fiche, avec le nombre de recettes qui la portent. */
data class TagSheet(val tag: String, val count: Int)

/** Nom proposé pour une collection faite d'une étiquette : « dessert » donne « Dessert ». */
internal fun collectionNameForTag(tag: String): String =
    tag.trim().replaceFirstChar { it.uppercase() }.take(CreateCollection.MAX_NAME)

/**
 * Étiquette touchée sur la fiche d'une recette (demande du propriétaire, 2026-12-08) : voir les
 * recettes qui la portent dans la bibliothèque, ou en faire une collection (copie ponctuelle, S32).
 */
@HiltViewModel
class TagActionsViewModel @Inject constructor(
    private val recipes: RecipeRepository,
    private val createWithRecipes: CreateCollectionWithRecipes,
    private val libraryTag: LibraryTagRequest
) : ViewModel() {

    private val _sheet = MutableStateFlow<TagSheet?>(null)
    val sheet: StateFlow<TagSheet?> = _sheet.asStateFlow()

    private val _opened = MutableStateFlow<String?>(null)

    /** Collection tout juste créée, à ouvrir par l'écran. */
    val opened: StateFlow<String?> = _opened.asStateFlow()

    fun open(tag: String) {
        viewModelScope.launch { _sheet.value = TagSheet(tag, tagged(tag).size) }
    }

    fun dismiss() {
        _sheet.value = null
    }

    fun showInLibrary() {
        val sheet = _sheet.value ?: return
        libraryTag.show(sheet.tag)
        _sheet.value = null
    }

    fun createCollection() {
        val sheet = _sheet.value ?: return
        _sheet.value = null
        viewModelScope.launch {
            val created = createWithRecipes(collectionNameForTag(sheet.tag), tagged(sheet.tag))
            _opened.value = created?.id?.toString()
        }
    }

    fun consumeOpened() {
        _opened.value = null
    }

    private suspend fun tagged(tag: String): List<RecipeId> =
        recipes.observeAll().first().filter { TagVocabulary.has(it.tags, tag) }.map { it.id }
}

/** Feuille d'une étiquette : voir ses recettes ou en faire une collection. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagActionsSheet(sheet: TagSheet, onShow: () -> Unit, onCreate: () -> Unit, onDismiss: () -> Unit) {
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.quoted, sheet.tag), style = MaterialTheme.typography.titleLarge)
                },
                supportingContent = {
                    Text(pluralStringResource(R.plurals.recipes_count, sheet.count, sheet.count))
                },
                colors = itemColors
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.tag_show_recipes)) },
                leadingContent = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable(onClick = onShow)
            )
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.tag_create_collection, collectionNameForTag(sheet.tag)))
                },
                supportingContent = { Text(stringResource(R.string.collection_from_tags_note)) },
                leadingContent = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable(onClick = onCreate)
            )
        }
    }
}
