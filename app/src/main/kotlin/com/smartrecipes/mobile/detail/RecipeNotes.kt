package com.smartrecipes.mobile.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R

object RecipeNotesTestTags {
    const val CARD = "recipe_notes_card"
}

/**
 * Notes de la recette (conseils, variantes, conservation), sous les ingrédients et les étapes. Elles
 * suivent la recette quand elle est partagée, contrairement à [PersonalNotesCard].
 */
@Composable
fun RecipeNotesCard(notes: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier
            .fillMaxWidth()
            .testTag(RecipeNotesTestTags.CARD)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.recipe_notes), style = MaterialTheme.typography.titleMedium)
            notes.lines().filter { it.isNotBlank() }.forEach {
                Text(it.trim(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
