package com.smartrecipes.mobile.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.files.CookbookPdf
import com.smartrecipes.mobile.library.RecipeCard
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipePickerSheet
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding

object CollectionDetailTestTags {
    const val ADD = "collection_detail_add"
    const val MENU = "collection_detail_menu"
    const val DELETE_DIALOG = "collection_detail_delete_dialog"
}

/** Contenu d'une collection (design §11.4). */
@Composable
fun CollectionDetailScreen(
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CollectionDetailViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val makingPdf by viewModel.makingPdf.collectAsStateWithLifecycle()
    val pdf by viewModel.pdf.collectAsStateWithLifecycle()
    val pdfFailed by viewModel.pdfFailed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(pdf) {
        pdf?.let { context.startActivity(CookbookPdf.shareIntent(context, it)) }
        if (pdf != null) viewModel.consumePdf()
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    var left by remember { mutableStateOf(false) }

    // Collection supprimée (ici ou ailleurs) : retour à la grille, une seule fois.
    val gone = state.deleted || (!state.loading && state.summary == null)
    LaunchedEffect(gone) {
        if (gone && !left) {
            left = true
            onBack()
        }
    }
    val summary = state.summary ?: return
    if (pdfFailed) {
        AlertDialog(
            onDismissRequest = viewModel::consumePdf,
            text = { Text(stringResource(R.string.cookbook_failed)) },
            confirmButton = { TextButton(onClick = viewModel::consumePdf) { Text(stringResource(R.string.close)) } }
        )
    }
    val collection = summary.collection

    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenHeader(
                title = listOfNotNull(collection.emoji, collection.name).joinToString(" "),
                subtitle = countLabel(summary.recipes.size, R.string.recipes_count_zero, R.plurals.recipes_count),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            ) {
                Box {
                    CircleIconButton(
                        Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.more_options),
                        onClick = { menuOpen = true },
                        modifier = Modifier.testTag(CollectionDetailTestTags.MENU)
                    )
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = {
                            menuOpen = false
                            renaming = true
                        })
                        if (summary.recipes.isNotEmpty()) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (makingPdf) R.string.cookbook_making else R.string.cookbook_menu
                                        )
                                    )
                                },
                                enabled = !makingPdf,
                                onClick = {
                                    menuOpen = false
                                    viewModel.makePdf()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.collections_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuOpen = false
                                confirmDelete = true
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (summary.recipes.isNotEmpty()) {
                PrimaryButton(
                    stringResource(R.string.shopping_add_recipes),
                    onClick = { picking = true },
                    icon = Icons.Rounded.Add,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = ScreenPadding, vertical = 14.dp)
                        .testTag(CollectionDetailTestTags.ADD)
                )
            }
        }
    ) { padding ->
        if (summary.recipes.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Outlined.GridView,
                    title = stringResource(R.string.collections_empty),
                    message = stringResource(R.string.collections_empty_detail)
                ) {
                    PrimaryButton(
                        stringResource(R.string.shopping_add_recipes),
                        onClick = { picking = true },
                        icon = Icons.Rounded.Add,
                        modifier = Modifier.testTag(CollectionDetailTestTags.ADD)
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(summary.recipes, key = { it.id.toString() }) { recipe ->
                    RecipeCard(recipe = recipe, onClick = { onOpenRecipe(recipe.id.toString()) })
                }
            }
        }
    }

    if (picking) {
        RecipePickerSheet(
            title = stringResource(R.string.collections_recipes_of, collection.name),
            recipes = state.library,
            selected = state.memberIds,
            onToggle = viewModel::toggle,
            onDismiss = { picking = false }
        )
    }

    if (renaming) {
        CollectionEditorDialog(
            title = stringResource(R.string.collections_rename),
            confirmLabel = stringResource(R.string.save),
            initialName = collection.name,
            initialEmoji = collection.emoji,
            onConfirm = { name, emoji ->
                viewModel.rename(name, emoji)
                renaming = false
            },
            onDismiss = { renaming = false }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            modifier = Modifier.testTag(CollectionDetailTestTags.DELETE_DIALOG),
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.collections_delete_title, collection.name)) },
            text = { Text(stringResource(R.string.collections_delete_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete()
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDelete = false }
                ) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
