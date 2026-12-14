package com.smartrecipes.mobile.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R

object TagEditorTestTags {
    const val INPUT = "tag_input"
}

private val ChipIconSize = 16.dp

/**
 * Étiquettes d'une recette, qui servent de filtres dans la bibliothèque : puces retirables, champ
 * d'ajout (virgule ou Entrée), suggestions tirées des étiquettes déjà employées ailleurs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditor(
    tags: List<String>,
    input: String,
    suggestions: List<String>,
    onInput: (String) -> Unit,
    onSubmit: () -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ai_tags), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.tags_editor_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tags.forEach { tag ->
                    InputChip(
                        selected = true,
                        onClick = { onRemove(tag) },
                        label = { Text(tag) },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.remove_item, tag),
                                modifier = Modifier.size(ChipIconSize)
                            )
                        }
                    )
                }
            }
        }
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            placeholder = { Text(stringResource(R.string.tags_placeholder)) },
            singleLine = true,
            trailingIcon = {
                if (input.isNotBlank()) {
                    TextButton(
                        onClick = onSubmit
                    ) { Text(stringResource(R.string.add)) }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag(TagEditorTestTags.INPUT)
        )
        if (suggestions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { suggestion ->
                    AssistChip(
                        onClick = { onAdd(suggestion) },
                        label = { Text(suggestion) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(ChipIconSize))
                        }
                    )
                }
            }
        }
    }
}
