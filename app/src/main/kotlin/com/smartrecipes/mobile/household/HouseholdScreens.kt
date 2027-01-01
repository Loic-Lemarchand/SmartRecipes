package com.smartrecipes.mobile.household

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.detail.RecipeNotesCard
import com.smartrecipes.mobile.ui.components.EmptyState
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.shared.domain.household.Household
import com.smartrecipes.shared.domain.household.HouseholdKind
import com.smartrecipes.shared.domain.household.HouseholdMember
import com.smartrecipes.shared.domain.household.InvitationCode
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.normalization.StepQuantities
import java.util.UUID

/** Dialogue ouvert sur l'écran « Famille et groupes ». */
private sealed interface HouseholdDialog {
    data class Create(val kind: HouseholdKind) : HouseholdDialog
    data object Join : HouseholdDialog
    data class Leave(val household: Household) : HouseholdDialog
    data class Remove(val household: Household, val member: HouseholdMember) : HouseholdDialog
}

/** « Famille et groupes » (S28) : gratuit, par code ou par lien. */
@Composable
fun HouseholdsScreen(
    onBack: () -> Unit,
    onOpenGroup: (UUID) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HouseholdsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<HouseholdDialog?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.household_title),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    stringResource(R.string.household_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item { SectionTitle(stringResource(R.string.household_family_section)) }
            item {
                val family = state.family
                if (family == null) {
                    Card {
                        Text(
                            stringResource(R.string.household_family_none),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        PrimaryButton(
                            stringResource(R.string.household_family_create),
                            onClick = { dialog = HouseholdDialog.Create(HouseholdKind.FAMILY) },
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    HouseholdCard(
                        household = family,
                        busy = state.busy,
                        onInvite = { viewModel.invite(family) },
                        onLeave = { dialog = HouseholdDialog.Leave(family) },
                        onRemove = { dialog = HouseholdDialog.Remove(family, it) }
                    )
                }
            }
            item { SectionTitle(stringResource(R.string.household_groups_section)) }
            items(state.groups, key = { it.id }) { group ->
                HouseholdCard(
                    household = group,
                    busy = state.busy,
                    onOpen = { onOpenGroup(group.id) },
                    onInvite = { viewModel.invite(group) },
                    onLeave = { dialog = HouseholdDialog.Leave(group) },
                    onRemove = { dialog = HouseholdDialog.Remove(group, it) }
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        stringResource(R.string.household_group_create),
                        onClick = { dialog = HouseholdDialog.Create(HouseholdKind.GROUP) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecondaryButton(
                        stringResource(R.string.household_join),
                        onClick = { dialog = HouseholdDialog.Join },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (state.busy) {
                item {
                    Box(
                        Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                }
            }
        }
    }

    state.invitation?.let { invitation ->
        InvitationDialog(invitation, onShare = {
            shareInvitation(context, invitation)
        }, onDismiss = viewModel::dismissInvitation)
    }
    state.pendingCode?.let { code ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingCode,
            title = { Text(stringResource(R.string.household_join)) },
            text = { Text(stringResource(R.string.household_join_link, InvitationCode.display(code))) },
            confirmButton = {
                TextButton(onClick = { viewModel.join(code) }) { Text(stringResource(R.string.household_join_confirm)) }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissPendingCode
                ) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
    when (val d = dialog) {
        is HouseholdDialog.Create -> NameDialog(
            title = stringResource(
                d.kind.pick(R.string.household_family_create, R.string.household_group_create)
            ),
            initial = stringResource(
                d.kind.pick(R.string.household_family_default_name, R.string.household_group_default_name)
            ),
            onConfirm = { name ->
                viewModel.create(d.kind, name)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        HouseholdDialog.Join -> CodeDialog(
            onConfirm = { code ->
                viewModel.join(code)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is HouseholdDialog.Leave -> LeaveDialog(
            household = d.household,
            onLeave = { keep ->
                viewModel.leave(d.household, keep)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is HouseholdDialog.Remove -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.household_remove_title)) },
            text = { Text(stringResource(R.string.household_remove_text, d.member.label(), d.household.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(d.household, d.member.userId)
                    dialog = null
                }) { Text(stringResource(R.string.household_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } }
        )
        null -> Unit
    }
}

@Composable
private fun HouseholdMember.label(): String = if (isMe) {
    stringResource(
        R.string.household_member_me
    )
} else {
    pseudo ?: stringResource(R.string.household_member_unnamed)
}

@Composable
private fun SectionTitle(text: String) {
    SectionLabel(text, Modifier.padding(top = 14.dp, bottom = 2.dp))
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun HouseholdCard(
    household: Household,
    busy: Boolean,
    onInvite: () -> Unit,
    onLeave: () -> Unit,
    onRemove: (HouseholdMember) -> Unit,
    onOpen: (() -> Unit)? = null
) {
    Card {
        Text(household.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(
                household.kind.pick(R.string.household_family_shares, R.string.household_group_shares)
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        household.members.forEach { member ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    member.label() + if (member.isOwner) " · " + stringResource(R.string.household_owner) else "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                if (household.iAmOwner && !member.isMe) {
                    IconButton(onClick = { onRemove(member) }, enabled = !busy) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.household_remove))
                    }
                }
            }
        }
        // Boutons empilés : côte à côte, ils étaient écrasés sur un téléphone ordinaire.
        onOpen?.let { open ->
            PrimaryButton(stringResource(R.string.group_recipes), onClick = open, modifier = Modifier.fillMaxWidth())
        }
        SecondaryButton(
            stringResource(R.string.household_invite),
            onClick = onInvite,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(onClick = onLeave, enabled = !busy) {
            Text(stringResource(R.string.household_leave), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun InvitationDialog(invitation: Invitation, onShare: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.household_invite_title, invitation.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    InvitationCode.display(invitation.code),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(stringResource(R.string.household_invite_detail), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onShare) { Text(stringResource(R.string.household_invite_share)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}

private fun shareInvitation(context: Context, invitation: Invitation) {
    val text = context.getString(
        invitation.kind.pick(R.string.household_invite_message_family, R.string.household_invite_message_group),
        invitation.name,
        InvitationCode.display(invitation.code),
        InvitationCode.link(invitation.code)
    )
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
private fun NameDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_NAME) },
                singleLine = true,
                label = { Text(stringResource(R.string.household_name)) }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.household_create))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun CodeDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.household_join)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.household_join_detail), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(MAX_CODE_INPUT) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.household_code)) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(code) }, enabled = InvitationCode.normalize(code) != null) {
                Text(stringResource(R.string.household_join_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** Quitter : une famille demande s'il faut garder une copie de la liste et du planning (décision du 2026-12-07). */
@Composable
private fun LeaveDialog(household: Household, onLeave: (keepCopy: Boolean) -> Unit, onDismiss: () -> Unit) {
    val family = household.kind == HouseholdKind.FAMILY
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (family) R.string.household_leave_family_title else R.string.household_leave_group_title
                )
            )
        },
        text = {
            Text(
                stringResource(
                    if (family) R.string.household_leave_family_text else R.string.household_leave_group_text
                )
            )
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (family) {
                    TextButton(onClick = { onLeave(true) }) { Text(stringResource(R.string.household_leave_keep)) }
                    TextButton(onClick = { onLeave(false) }) {
                        Text(stringResource(R.string.household_leave_empty), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = { onLeave(true) }) {
                        Text(stringResource(R.string.household_leave), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

/** Un groupe : recettes communes (lues en ligne), partager une des siennes. */
@Composable
fun GroupScreen(
    onBack: () -> Unit,
    onOpenRecipe: (RecipeId) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GroupViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenHeader(
                title = state.group?.name ?: stringResource(R.string.group_recipes),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val recipes = state.recipes
            when {
                recipes == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        PrimaryButton(
                            stringResource(R.string.group_share_recipe),
                            onClick = { picking = true },
                            enabled = !state.busy,
                            icon = Icons.Rounded.Add,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (recipes.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Outlined.Groups,
                                title = stringResource(R.string.group_empty),
                                message = stringResource(R.string.group_empty_detail)
                            )
                        }
                    }
                    items(recipes, key = { it.recipeId }) { card ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().clickable { onOpenRecipe(card.recipeId) }
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        card.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (card.mine) {
                                            stringResource(R.string.group_by_me)
                                        } else {
                                            stringResource(
                                                R.string.group_by,
                                                card.author ?: stringResource(R.string.household_member_unnamed)
                                            )
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (card.mine) {
                                    IconButton(onClick = { viewModel.unshare(card.recipeId) }, enabled = !state.busy) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = stringResource(R.string.group_unshare)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (picking) {
        val shared = state.recipes.orEmpty().map { it.recipeId }.toSet()
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.group_share_recipe)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(state.library.filter { it.id !in shared }, key = { it.id }) { recipe ->
                        Text(
                            recipe.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.share(recipe.id)
                                    picking = false
                                }
                                .padding(vertical = 12.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

/** Recette d'un autre membre : lecture seule et « Copier dans mes recettes ». */
@Composable
fun SharedRecipeScreen(
    onBack: () -> Unit,
    onOpenCopy: (RecipeId) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SharedRecipeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.copiedId) { state.copiedId?.let(onOpenCopy) }
    val recipe = state.shared?.recipe

    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenHeader(
                title = recipe?.title ?: stringResource(R.string.shared_recipe_title),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                recipe == null -> EmptyState(
                    icon = Icons.Outlined.Groups,
                    title = stringResource(R.string.shared_recipe_gone),
                    message = stringResource(R.string.shared_recipe_gone_detail),
                    modifier = Modifier.align(Alignment.Center)
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        state.shared?.author?.let {
                            Text(
                                stringResource(R.string.group_by, it),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    item {
                        PrimaryButton(
                            stringResource(R.string.shared_recipe_copy),
                            onClick = viewModel::copy,
                            loading = state.copying,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        )
                    }
                    item { SectionTitle(stringResource(R.string.shared_recipe_ingredients)) }
                    items(recipe.ingredients, key = { it.id }) { ing ->
                        val quantity = QuantityFormatter.format(
                            ing.quantity,
                            ing.unit,
                            UnitSystem.METRIC,
                            recipe.servings,
                            null,
                            customUnit = ing.customUnit
                        )
                        Text(
                            listOf(quantity, listOfNotNull(ing.name, ing.note).joinToString(", "))
                                .filter { it.isNotBlank() }
                                .joinToString(" "),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    item { SectionTitle(stringResource(R.string.shared_recipe_steps)) }
                    items(recipe.steps, key = { it.id }) { step ->
                        Text(
                            "${step.position + 1}. ${StepQuantities.text(recipe, step)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    recipe.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                        item { RecipeNotesCard(notes, modifier = Modifier.padding(vertical = 8.dp)) }
                    }
                }
            }
        }
    }
}

private const val MAX_NAME = 40
private const val MAX_CODE_INPUT = 200

/** Texte selon la sorte de cercle. */
internal fun HouseholdKind.pick(family: Int, group: Int): Int = if (this == HouseholdKind.FAMILY) family else group
