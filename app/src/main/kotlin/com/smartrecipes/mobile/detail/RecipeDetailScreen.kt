package com.smartrecipes.mobile.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeDetailScreen(modifier: Modifier = Modifier, viewModel: RecipeDetailViewModel = hiltViewModel()) {
    val recipe by viewModel.recipe.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(recipe?.title ?: "Recette") }) }
    ) { padding ->
        val r = recipe
        if (r == null) {
            Text("Chargement…", modifier = Modifier.padding(padding).padding(16.dp))
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            r.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            val info = buildList {
                r.servings?.let { add("$it portions") }
                r.totalTimeMin?.let { add("$it min") }
                r.difficulty?.let { add(it.name) }
            }.joinToString(" · ")
            if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.labelLarge)

            if (r.ingredients.isNotEmpty()) {
                Text("Ingrédients", style = MaterialTheme.typography.titleMedium)
                r.ingredients.forEach { ing ->
                    val qty = ing.quantity
                        ?.let { q -> "${formatQty(q)} ${ing.unit?.name.orEmpty()} ".trim() + " " }
                        ?: ""
                    Text("• $qty${ing.name}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (r.steps.isNotEmpty()) {
                Text("Étapes", style = MaterialTheme.typography.titleMedium)
                r.steps.forEachIndexed { i, step ->
                    Text("${i + 1}. ${step.text}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            r.sourceName?.let { Text("Source : $it", style = MaterialTheme.typography.labelSmall) }
        }
    }
}

private fun formatQty(q: Double): String = if (q == q.toLong().toDouble()) q.toLong().toString() else q.toString()
