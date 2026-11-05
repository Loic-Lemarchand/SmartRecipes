package com.smartrecipes.mobile.community

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.ui.components.AiSpinner
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Règles de la communauté acceptées sur cet appareil (demandées au premier « Publier »). */
@Singleton
class CommunityRules @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val accepted: Boolean get() = prefs.getBoolean(KEY_ACCEPTED, false)

    fun accept() = prefs.edit().putBoolean(KEY_ACCEPTED, true).apply()

    private companion object {
        const val PREFS = "community"
        const val KEY_ACCEPTED = "rules_accepted"
    }
}

/** Longueur minimale d'un pseudo (le serveur vérifie le reste). */
const val PSEUDO_MIN = 3
const val PSEUDO_MAX = 24

/**
 * Pseudo public, et au premier « Publier » les règles de la communauté à accepter. [error] vient du
 * serveur (pseudo pris, réservé…).
 */
@Composable
fun PseudoDialog(
    initial: String,
    askRules: Boolean,
    saving: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pseudo by rememberSaveable { mutableStateOf(initial) }
    var accepted by rememberSaveable { mutableStateOf(!askRules) }
    val valid = pseudo.trim().length in PSEUDO_MIN..PSEUDO_MAX
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (askRules) "Publier dans la communauté" else "Pseudo public") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = pseudo,
                    onValueChange = { pseudo = it.take(PSEUDO_MAX) },
                    label = { Text("Pseudo public") },
                    singleLine = true,
                    enabled = !saving,
                    isError = error != null,
                    supportingText = {
                        Text(error ?: "Affiché avec vos recettes publiques. 3 à 24 caractères.")
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
                if (askRules) {
                    Text(
                        "• Partagez des recettes que vous avez le droit de publier ; la source d’une recette " +
                            "importée est toujours affichée.\n" +
                            "• Rien de dangereux, d’offensant ni de publicitaire.\n" +
                            "• L’IA relit chaque recette, puis 3 membres la vérifient avant qu’elle soit " +
                            "visible de tous.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = accepted, enabled = !saving, role = Role.Checkbox) { accepted = it },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = accepted, onCheckedChange = null)
                        Text("J’accepte les règles de la communauté", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pseudo.trim()) }, enabled = valid && accepted && !saving) {
                if (saving) AiSpinner(size = 18.dp) else Text(if (askRules) "Publier" else "Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("Annuler") }
        }
    )
}
