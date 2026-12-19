package com.smartrecipes.mobile.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R

/**
 * Explications masquables (demande du propriétaire, 2026-12-14) : une carte d'aide par écran, que
 * « J'ai compris » fait disparaître pour de bon. « Revoir les explications » (Compte) les réaffiche.
 */
object Hints {
    private const val PREFS = "hints"

    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Réaffiche toutes les explications masquées. */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

/**
 * Carte d'explication : titre, texte, points à retenir cochés, et « J'ai compris » qui la masque
 * (clé [key], une par écran).
 */
@Composable
fun HintCard(
    key: String,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    points: List<String> = emptyList(),
    icon: ImageVector = Icons.Outlined.Lightbulb
) {
    val context = LocalContext.current
    val prefs = remember { Hints.prefs(context) }
    var visible by rememberSaveable(key) { mutableStateOf(!prefs.getBoolean(key, false)) }
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(visible = visible, exit = shrinkVertically() + fadeOut(), modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                points.forEach { point ->
                    Row(
                        modifier = Modifier.padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.padding(top = 2.dp).size(16.dp)
                        )
                        Text(point, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
                TextButton(
                    onClick = {
                        prefs.edit().putBoolean(key, true).apply()
                        visible = false
                    },
                    modifier = Modifier.align(Alignment.End)
                ) { Text(stringResource(R.string.hint_got_it), style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}

/** Titre d'une partie d'écran, bien détaché de ce qui précède (séparations demandées le 2026-12-14). */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
