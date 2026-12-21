package com.smartrecipes.mobile.cooking

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.CookingPot

object CookingMiniBarTestTags {
    const val BAR = "cooking_mini_bar"
}

/**
 * Mini-barre de cuisine, au-dessus de la navigation, sur tous les écrans : recette et étape en
 * cours, minuteur le plus urgent avec pause et arrêt. Toucher la barre rouvre le panneau sur
 * la fiche. Sans recette en cours (cuisine arrêtée), elle ne montre que les minuteurs restants.
 */
@Composable
fun CookingMiniBar(
    onOpenRecipe: (recipeId: String) -> Unit,
    modifier: Modifier = Modifier,
    controls: KitchenControlsViewModel = hiltViewModel()
) {
    val state by controls.state.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = state.showMiniBar,
        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
        modifier = modifier
    ) {
        val session = state.session
        val timer = state.mostUrgent
        val recipeId = session?.recipeId ?: timer?.recipeId ?: return@AnimatedVisibility
        Surface(
            onClick = {
                if (session != null) controls.openPanel()
                onOpenRecipe(recipeId)
            },
            // Assortie à la barre d'onglets flottante (refonte 2026-12-13) : pilule blanche bordée, ombrée.
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag(CookingMiniBarTestTags.BAR)
        ) {
            Row(
                Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CookingPot(size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        session?.title ?: timer?.recipeTitle.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val count = state.timers.size
                    val stepText = session?.let {
                        stringResource(com.smartrecipes.shared.R.string.kitchen_step_of, it.stepIndex + 1, it.stepCount)
                    }
                    val timersText = if (count > 1 || (session == null && count == 1)) {
                        pluralStringResource(R.plurals.cooking_timers, count, count)
                    } else {
                        null
                    }
                    val subtitle = listOfNotNull(stepText, timersText).joinToString(" · ")
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (timer != null) {
                    TimerPill(
                        timer = timer,
                        now = state.now,
                        onClick = {
                            if (session != null) controls.openPanel()
                            onOpenRecipe(timer.recipeId)
                        },
                        onToggle = { controls.toggleTimer(timer.id) }
                    )
                    IconButton(onClick = { controls.stopTimer(timer.id) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Stop, contentDescription = stringResource(R.string.timer_stop))
                    }
                } else if (session != null) {
                    IconButton(onClick = { controls.finish(cooked = false) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cooking_stop))
                    }
                }
            }
        }
    }
}
