package com.smartrecipes.mobile.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.model.CookingJob
import java.net.URI

/**
 * Menu de choix (2026-12-21) : la source (page, texte, photos) contient plusieurs recettes, celles
 * qui sont cochées partent chacune en cuisson. Rien n'est coché au départ : chaque recette importée
 * peut compter dans le quota d'IA du jour.
 */
@Composable
internal fun ChoiceContent(
    job: CookingJob,
    onImport: (Set<Int>) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val choices = job.choices
    var selected by rememberSaveable(job.id) { mutableStateOf(arrayListOf<Int>()) }
    var sent by rememberSaveable(job.id) { mutableStateOf(false) }
    val all = selected.size == choices.size

    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp)) {
                    Text(
                        pluralStringResource(R.plurals.job_choice_found, choices.size, choices.size),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        stringResource(R.string.job_choice_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item {
                ChoiceRow(
                    title = stringResource(R.string.job_choice_all),
                    detail = null,
                    state = when {
                        all -> ToggleableState.On
                        selected.isEmpty() -> ToggleableState.Off
                        else -> ToggleableState.Indeterminate
                    },
                    onToggle = { selected = if (all) arrayListOf() else ArrayList(choices.indices.toList()) }
                )
                HorizontalDivider(Modifier.padding(horizontal = ScreenPadding))
            }
            itemsIndexed(choices) { index, choice ->
                val checked = index in selected
                ChoiceRow(
                    title = choice.title,
                    detail = choice.url?.let(::hostOf),
                    state = ToggleableState(checked),
                    onToggle = { selected = ArrayList(if (checked) selected - index else selected + index) }
                )
            }
        }
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = ScreenPadding, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PrimaryButton(
                text = if (selected.isEmpty()) {
                    stringResource(R.string.job_choice_submit_empty)
                } else {
                    pluralStringResource(R.plurals.job_choice_submit, selected.size, selected.size)
                },
                onClick = {
                    sent = true
                    onImport(selected.toSet())
                },
                enabled = selected.isNotEmpty(),
                loading = sent,
                modifier = Modifier.fillMaxWidth().testTag(KitchenTestTags.CHOICE_SUBMIT)
            )
            TextButton(onClick = onDelete, enabled = !sent) { Text(stringResource(R.string.job_choice_none)) }
        }
    }
}

@Composable
private fun ChoiceRow(title: String, detail: String?, state: ToggleableState, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(state == ToggleableState.On, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 56.dp)
            .padding(horizontal = ScreenPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TriStateCheckbox(state = state, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun hostOf(url: String): String? = runCatching { URI(url).host?.removePrefix("www.") }.getOrNull()
