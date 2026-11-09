package com.smartrecipes.mobile.create

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.smartrecipes.mobile.R

/**
 * Liste éditable façon « une ligne par carte » (ingrédients, étapes) : poignée pour réordonner,
 * texte modifiable sur place, croix pour supprimer, et un champ final « ajouter ou coller » où un
 * texte de plusieurs lignes devient plusieurs lignes (saisie manuelle et collage, même système).
 */
@Composable
fun EditableLineList(
    title: String,
    hint: String?,
    placeholder: String,
    lines: List<EditorLine>,
    input: String,
    onInputChange: (String) -> Unit,
    onChange: (index: Int, text: String) -> Unit,
    onRemove: (index: Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    numbered: Boolean = false,
    testTagPrefix: String = "lines"
) {
    val spacing = 10.dp
    val spacingPx = with(LocalDensity.current) { spacing.toPx() }
    val heights = remember { mutableStateMapOf<String, Int>() }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val currentLines by rememberUpdatedState(lines)
    val currentOnMove by rememberUpdatedState(onMove)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            hint?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        var stepNumber = 0
        lines.forEachIndexed { index, line ->
            if (!line.isHeader) stepNumber++
            val number = stepNumber
            key(line.key) {
                val dragging = draggedKey == line.key
                LineRow(
                    line = line,
                    number = if (numbered && !line.isHeader) number else null,
                    dragging = dragging,
                    onChange = { onChange(index, it) },
                    onRemove = { onRemove(index) },
                    modifier = Modifier
                        .onSizeChanged { heights[line.key] = it.height }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                        .testTag("${testTagPrefix}_row_$index"),
                    handleModifier = Modifier.pointerInput(line.key) {
                        detectDragGestures(
                            onDragStart = {
                                draggedKey = line.key
                                dragOffset = 0f
                            },
                            onDragEnd = {
                                draggedKey = null
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                draggedKey = null
                                dragOffset = 0f
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val all = currentLines
                                val from = all.indexOfFirst { it.key == line.key }
                                if (from < 0) return@detectDragGestures
                                // Échange avec la voisine dès que la carte dépasse la moitié de celle-ci.
                                if (dragOffset > 0 && from < all.lastIndex) {
                                    val next = (heights[all[from + 1].key] ?: 0) + spacingPx
                                    if (dragOffset > next / 2) {
                                        currentOnMove(from, from + 1)
                                        dragOffset -= next
                                    }
                                } else if (dragOffset < 0 && from > 0) {
                                    val previous = (heights[all[from - 1].key] ?: 0) + spacingPx
                                    if (-dragOffset > previous / 2) {
                                        currentOnMove(from, from - 1)
                                        dragOffset += previous
                                    }
                                }
                            }
                        )
                    }
                )
            }
        }

        AddField(
            value = input,
            placeholder = placeholder,
            onValueChange = onInputChange,
            testTag = "${testTagPrefix}_add"
        )
    }
}

@Composable
private fun LineRow(
    line: EditorLine,
    number: Int?,
    dragging: Boolean,
    onChange: (String) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier,
    handleModifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (line.isHeader) colors.surfaceContainer else colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (dragging) colors.primary else colors.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .then(if (dragging) Modifier.shadow(8.dp, shape) else Modifier)
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp).padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(handleModifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.DragIndicator,
                    contentDescription = stringResource(R.string.move),
                    tint = colors.onSurfaceVariant
                )
            }
            number?.let {
                Text(
                    "$it",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                    modifier = Modifier.widthIn(min = 20.dp).padding(end = 8.dp)
                )
            }
            BasicTextField(
                value = line.text,
                onValueChange = onChange,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = colors.onSurface,
                    fontWeight = if (line.isHeader) FontWeight.Bold else null
                ),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 14.dp)
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.delete_quoted, line.text.take(30)),
                    tint = colors.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Champ d'ajout : Entrée valide la ligne ; un collage de plusieurs lignes en ajoute plusieurs
 * (découpage fait par l'appelant, qui garde aussi le texte non validé pour l'enregistrement).
 */
@Composable
private fun AddField(value: String, placeholder: String, onValueChange: (String) -> Unit, testTag: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(testTag)
    )
}
