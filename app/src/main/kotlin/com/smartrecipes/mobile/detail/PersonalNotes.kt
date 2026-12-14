package com.smartrecipes.mobile.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.smartrecipes.mobile.R

/** Note sur 5 et notes libres de l'utilisateur pour une recette (N14, audit N1). */
data class PersonalNotes(val rating: Int? = null, val notes: String? = null) {
    companion object {
        /** Limite de la base (`personal_notes`, 10 000 caractères). */
        const val MAX_LENGTH = 10_000
        private const val MAX_STARS = 5

        /** Toucher l'étoile déjà choisie retire la note ; hors 1..5 : aucune note. */
        fun nextRating(current: Int?, touched: Int): Int? = when {
            touched !in 1..MAX_STARS -> null
            touched == current -> null
            else -> touched
        }

        /** Texte vide → pas de note ; coupé à [MAX_LENGTH]. */
        fun clean(text: String): String? = text.trim().take(MAX_LENGTH).ifEmpty { null }
    }
}

object PersonalNotesTestTags {
    const val CARD = "personal_notes_card"
    const val FIELD = "personal_notes_field"
    fun star(n: Int) = "personal_star_$n"
}

/** Carte « Mes notes » de la fiche : étoiles et texte, modifiable dans une fenêtre. */
@Composable
fun PersonalNotesCard(
    personal: PersonalNotes,
    onRate: (Int) -> Unit,
    onSaveNotes: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier
            .fillMaxWidth()
            .testTag(PersonalNotesTestTags.CARD)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.personal_notes_title), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (n in 1..5) {
                    val filled = (personal.rating ?: 0) >= n
                    IconButton(onClick = { onRate(n) }, modifier = Modifier.testTag(PersonalNotesTestTags.star(n))) {
                        Icon(
                            if (filled) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = stringResource(R.string.personal_rating_star, n),
                            tint = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
            personal.notes?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = { editing = true }) {
                Text(
                    stringResource(
                        if (personal.notes == null) R.string.personal_notes_add else R.string.personal_notes_edit
                    )
                )
            }
        }
    }
    if (editing) {
        NotesDialog(
            initial = personal.notes.orEmpty(),
            onSave = {
                onSaveNotes(it)
                editing = false
            },
            onDismiss = { editing = false }
        )
    }
}

@Composable
private fun NotesDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.personal_notes_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(PersonalNotes.MAX_LENGTH) },
                placeholder = { Text(stringResource(R.string.personal_notes_hint)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp)
                    .testTag(PersonalNotesTestTags.FIELD)
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
