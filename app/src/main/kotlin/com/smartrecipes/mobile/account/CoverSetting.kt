package com.smartrecipes.mobile.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.CoverSource

/**
 * « Image des recettes importées » : dessin de l'IA ou photo libre de droits, quand la page importée
 * n'a pas de photo. Le dessin demande l'IA avancée ; sans elle, seule la photo libre s'applique.
 */
@Composable
fun CoverSourceCard(source: CoverSource, heavyAi: Boolean, onSelect: (CoverSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.selectableGroup()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
                Text(stringResource(R.string.cover_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.cover_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            CoverSource.entries.forEachIndexed { index, option ->
                if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                val detail = if (option == CoverSource.DRAWING && !heavyAi) {
                    stringResource(R.string.cover_disabled, stringResource(option.detail))
                } else {
                    stringResource(option.detail)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = source == option,
                            onClick = { onSelect(option) },
                            role = Role.RadioButton
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = source == option, onClick = null)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(option.label), style = MaterialTheme.typography.bodyLarge)
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
