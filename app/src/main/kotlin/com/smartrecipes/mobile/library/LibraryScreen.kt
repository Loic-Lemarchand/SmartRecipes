package com.smartrecipes.mobile.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.shared.domain.model.Recipe

object LibraryTestTags {
    const val LIST = "library_list"
    const val EMPTY = "library_empty"
    const val FAB = "library_fab"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onCreate: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onImport: () -> Unit,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Bibliothèque") },
                actions = { TextButton(onClick = onOpenDevices) { Text("Appareils") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onCreate, modifier = Modifier.testTag(LibraryTestTags.FAB)) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        },
    ) { padding ->
        when {
            state.isEmpty -> EmptyState(
                onCreate = onCreate,
                onImport = onImport,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag(LibraryTestTags.LIST),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.recipes, key = { it.id.toString() }) { recipe ->
                    RecipeCard(recipe = recipe, onClick = { onOpenRecipe(recipe.id.toString()) })
                }
            }
        }
    }
}

@Composable
private fun RecipeCard(recipe: Recipe, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(recipe.title, style = MaterialTheme.typography.titleMedium)
            val subtitle = buildString {
                recipe.totalTimeMin?.let { append("$it min") }
                if (recipe.tags.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append(recipe.tags.take(3).joinToString(", "))
                }
            }
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EmptyState(onCreate: () -> Unit, onImport: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.testTag(LibraryTestTags.EMPTY), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Aucune recette pour l'instant", style = MaterialTheme.typography.titleMedium)
            Text(
                "Créez une recette ou importez-en une depuis un texte.",
                style = MaterialTheme.typography.bodyMedium,
            )
            androidx.compose.material3.Button(onClick = onCreate) { Text("Créer une recette") }
            androidx.compose.material3.OutlinedButton(onClick = onImport) { Text("Importer un texte") }
        }
    }
}
