package com.smartrecipes.mobile.files

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecipeFileActionsState(
    val exporting: Boolean = false,
    val exported: ExportedFile? = null,
    val confirmDelete: Boolean = false,
    val deleting: Boolean = false,
    /** Recette supprimée : la fiche se ferme. */
    val deleted: Boolean = false,
    val message: String? = null
)

/** « Exporter » et « Supprimer » depuis la fiche d'une recette ; même argument de navigation. */
@HiltViewModel
class RecipeFileActionsViewModel @Inject constructor(
    observeRecipe: ObserveRecipe,
    private val files: RecipeFiles,
    savedState: SavedStateHandle
) : ViewModel() {

    private val recipeId: UUID = UUID.fromString(requireNotNull(savedState["recipeId"]))
    private val recipe = observeRecipe(recipeId).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _state = MutableStateFlow(RecipeFileActionsState())
    val state: StateFlow<RecipeFileActionsState> = _state.asStateFlow()

    fun export() {
        val r = recipe.value ?: return
        if (_state.value.exporting) return
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            try {
                val file = files.export(listOf(r))
                _state.update { it.copy(exporting = false, exported = file) }
            } catch (_: IOException) {
                _state.update {
                    it.copy(
                        exporting = false,
                        message = "L’export a échoué. Libérez de l’espace et réessayez."
                    )
                }
            }
        }
    }

    fun dismissExport() = _state.update { it.copy(exported = null) }

    fun saveExport(target: Uri) {
        val file = _state.value.exported ?: return
        _state.update { it.copy(exported = null) }
        viewModelScope.launch {
            val ok = files.saveTo(file, target)
            _state.update {
                it.copy(
                    message = if (ok) "Fichier enregistré." else "Le fichier n’a pas pu être enregistré."
                )
            }
        }
    }

    fun askDelete() = _state.update { it.copy(confirmDelete = true) }

    fun dismissDelete() = _state.update { it.copy(confirmDelete = false) }

    fun delete() {
        val r = recipe.value ?: return
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true) }
        viewModelScope.launch {
            files.delete(listOf(r))
            _state.update { it.copy(deleting = false, confirmDelete = false, deleted = true) }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}

/** Bouton « ⋮ » de la fiche : exporter (partage privé) ou supprimer la recette. */
@Composable
fun RecipeMoreMenu(onExport: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        CircleIconButton(Icons.Rounded.MoreVert, contentDescription = "Plus d’actions", onClick = {
            open = true
        }, bordered = false)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Exporter (partage privé)") },
                leadingIcon = { Icon(Icons.Rounded.IosShare, contentDescription = null) },
                onClick = {
                    open = false
                    onExport()
                }
            )
            DropdownMenuItem(
                text = { Text("Supprimer", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                onClick = {
                    open = false
                    onDelete()
                }
            )
        }
    }
}

@Composable
fun DeleteRecipeDialog(deleting: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
        title = { Text("Supprimer cette recette ?") },
        text = {
            Text(
                "Elle disparaît de votre bibliothèque sur tous vos appareils. " +
                    "Ce qui a été publié dans la Communauté y reste."
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !deleting) {
                Text("Supprimer", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !deleting) { Text("Annuler") } }
    )
}
