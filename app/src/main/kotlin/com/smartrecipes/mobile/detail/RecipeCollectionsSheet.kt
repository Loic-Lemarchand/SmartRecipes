package com.smartrecipes.mobile.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.usecase.collection.AddRecipeToCollection
import com.smartrecipes.shared.domain.usecase.collection.CreateCollectionWithRecipes
import com.smartrecipes.shared.domain.usecase.collection.ObserveCollectionMemberships
import com.smartrecipes.shared.domain.usecase.collection.ObserveCollections
import com.smartrecipes.shared.domain.usecase.collection.RemoveRecipeFromCollection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Une collection et la présence de la recette dedans (feuille « Ajouter à une collection »). */
data class CollectionChoice(val collection: RecipeCollection, val member: Boolean)

/** Collections dans l'ordre de l'onglet Collections, cochées si elles contiennent [recipeId]. */
internal fun collectionChoices(
    collections: List<RecipeCollection>,
    memberships: Map<CollectionId, List<RecipeId>>,
    recipeId: RecipeId
): List<CollectionChoice> = collections.map { CollectionChoice(it, recipeId in memberships[it.id].orEmpty()) }

/** Ajout ou retrait d'une recette dans les collections depuis sa fiche (N13, audit N1). */
@HiltViewModel
class RecipeCollectionsViewModel @Inject constructor(
    observeCollections: ObserveCollections,
    observeMemberships: ObserveCollectionMemberships,
    private val addRecipe: AddRecipeToCollection,
    private val removeRecipe: RemoveRecipeFromCollection,
    private val createWithRecipes: CreateCollectionWithRecipes
) : ViewModel() {

    val collections: StateFlow<Pair<List<RecipeCollection>, Map<CollectionId, List<RecipeId>>>?> =
        combine(observeCollections(), observeMemberships()) { cols, members -> cols to members }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggle(choice: CollectionChoice, recipeId: RecipeId) {
        viewModelScope.launch {
            if (choice.member) {
                removeRecipe(
                    choice.collection.id,
                    recipeId
                )
            } else {
                addRecipe(choice.collection.id, recipeId)
            }
        }
    }

    /** Nouvelle collection qui contient déjà la recette. */
    fun create(name: String, recipeId: RecipeId) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch { createWithRecipes(clean, listOf(recipeId)) }
    }
}

object RecipeCollectionsTestTags {
    const val NEW_NAME = "recipe_collections_new_name"
}

/** Feuille « Ajouter à une collection » : cocher ou décocher, créer une collection avec la recette. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeCollectionsSheet(
    recipeId: RecipeId,
    onDismiss: () -> Unit,
    viewModel: RecipeCollectionsViewModel = hiltViewModel()
) {
    val data by viewModel.collections.collectAsStateWithLifecycle()
    val choices = data?.let { (cols, members) -> collectionChoices(cols, members, recipeId) }.orEmpty()
    var newName by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.add_to_collection), style = MaterialTheme.typography.titleLarge)
            if (data != null && choices.isEmpty()) {
                Text(
                    stringResource(R.string.collections_none_detail),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LazyColumn(Modifier.fillMaxWidth()) {
                items(choices, key = { it.collection.id.toString() }) { choice ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggle(choice, recipeId) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = choice.member, onCheckedChange = { viewModel.toggle(choice, recipeId) })
                        Text(
                            listOfNotNull(choice.collection.emoji, choice.collection.name).joinToString(" "),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.collections_name_placeholder)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(RecipeCollectionsTestTags.NEW_NAME)
                )
                TextButton(
                    onClick = {
                        viewModel.create(newName, recipeId)
                        newName = ""
                    },
                    enabled = newName.isNotBlank()
                ) { Text(stringResource(R.string.collections_create)) }
            }
        }
    }
}
