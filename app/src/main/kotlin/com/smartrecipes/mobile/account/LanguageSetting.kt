package com.smartrecipes.mobile.account

import android.app.Activity
import android.os.Build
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.i18n.AppLanguage
import com.smartrecipes.shared.i18n.AppLanguageSettings

/**
 * Langue de l'application : celle du téléphone, ou une langue traduite au choix. Chaque langue est
 * affichée dans sa propre langue (« English », « Français »). Android 13+ applique le choix
 * immédiatement ; avant, l'écran est recréé.
 */
@Composable
fun LanguageCard() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var current by remember { mutableStateOf(AppLanguageSettings.current(context)) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.selectableGroup()) {
            (listOf(AppLanguage.SYSTEM) + AppLanguage.translated).forEachIndexed { index, language ->
                if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                val label = language.nativeName ?: stringResource(R.string.account_language_system)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = current == language,
                            onClick = {
                                if (current == language) return@selectable
                                current = language
                                AppLanguageSettings.set(context, language)
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                    (context as? Activity)?.recreate()
                                }
                            },
                            role = Role.RadioButton
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = current == language, onClick = null)
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
