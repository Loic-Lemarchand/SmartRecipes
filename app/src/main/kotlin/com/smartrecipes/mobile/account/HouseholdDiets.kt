package com.smartrecipes.mobile.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NoFood
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.detail.dietLabel
import com.smartrecipes.shared.domain.model.DietFlag

/**
 * « Mon foyer » : régimes et allergies de la maison (2026-12-07). Servent au filtre « Pour mon
 * foyer » de la bibliothèque, qui masque les recettes dont un ingrédient les contredit.
 */
@Composable
fun HouseholdDietsCard(diets: Set<DietFlag>, onChange: (Set<DietFlag>) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val labels = DietFlag.entries.filter { it in diets }.map { stringResource(dietLabel(it)) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        AccountRow(
            Icons.Outlined.NoFood,
            stringResource(R.string.household_diets),
            if (labels.isEmpty()) stringResource(R.string.household_diets_none) else labels.joinToString(", "),
            onClick = { editing = true }
        )
    }
    if (editing) {
        HouseholdDietsDialog(
            initial = diets,
            onConfirm = {
                onChange(it)
                editing = false
            },
            onDismiss = { editing = false }
        )
    }
}

@Composable
private fun HouseholdDietsDialog(initial: Set<DietFlag>, onConfirm: (Set<DietFlag>) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.household_diets)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DietFlag.entries.forEach { flag ->
                    val checked = flag in chosen
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Checkbox) { chosen = if (checked) chosen - flag else chosen + flag },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Text(stringResource(dietLabel(flag)), modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Text(
                    stringResource(R.string.household_diets_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(chosen) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** « Mon frigo dans les courses » : interrupteur sous « Mon foyer ». */
@Composable
fun PantryCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.padding(top = 10.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = enabled, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.pantry_setting), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.pantry_setting_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
    }
}
