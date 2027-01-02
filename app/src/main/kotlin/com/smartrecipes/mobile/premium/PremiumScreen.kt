package com.smartrecipes.mobile.premium

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.asString
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Écran « Faitout Premium » (offre-payante.md §2) : ce que l'abonnement apporte, les deux formules
 * (prix lus chez Google Play), l'information sur le renouvellement exigée avant l'achat, et la
 * gestion de l'abonnement une fois abonné.
 */
@Composable
fun PremiumScreen(
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PremiumViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        ScreenHeader(
            title = stringResource(R.string.premium_title),
            subtitle = stringResource(R.string.premium_subtitle),
            onBack = onBack
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Features()
            state.message?.let { Notice(it.asString()) }
            when {
                state.needsAccount -> {
                    Notice(stringResource(R.string.premium_account_needed))
                    PrimaryButton(
                        stringResource(R.string.guest_create),
                        onClick = onOpenLogin,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                state.status.premium -> Subscribed(state.status, onManage = { openManage(context) })
                state.loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.premium_loading))
                }
                state.plans.isEmpty() -> {
                    Notice(stringResource(R.string.premium_unavailable))
                    SecondaryButton(stringResource(R.string.premium_retry), onClick = viewModel::load)
                }
                else -> Offers(
                    state = state,
                    onSelect = viewModel::select,
                    onSubscribe = { context.findActivity()?.let(viewModel::subscribe) }
                )
            }
        }
    }
}

@Composable
private fun Features() {
    val items = listOf(
        R.string.premium_feature_illustrate,
        R.string.premium_feature_assistant,
        R.string.premium_feature_workshop,
        R.string.premium_feature_nutrition,
        R.string.premium_feature_fridge,
        R.string.premium_feature_tags
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { id ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(id), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text(
            stringResource(R.string.premium_free_stays_free),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Offers(state: PremiumUiState, onSelect: (PremiumPlans.Period) -> Unit, onSubscribe: () -> Unit) {
    state.plans.forEach { plan ->
        PlanCard(
            plan = plan,
            selected = plan.period == state.selected,
            saving = state.savingPercent.takeIf { plan.period == PremiumPlans.Period.YEARLY },
            onClick = { onSelect(plan.period) }
        )
    }
    PrimaryButton(stringResource(R.string.premium_subscribe), onClick = onSubscribe, modifier = Modifier.fillMaxWidth())
    Text(
        stringResource(R.string.premium_renewal_notice),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun PlanCard(plan: PremiumPlans.Plan, selected: Boolean, saving: Int?, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RadioButton(selected = selected, onClick = null)
            Column(Modifier.weight(1f)) {
                val yearly = plan.period == PremiumPlans.Period.YEARLY
                Text(
                    stringResource(if (yearly) R.string.premium_plan_yearly else R.string.premium_plan_monthly),
                    style = MaterialTheme.typography.titleSmall
                )
                val price = stringResource(
                    if (yearly) R.string.premium_per_year else R.string.premium_per_month,
                    plan.price
                )
                val trial = plan.freeTrialDays?.let { pluralStringResource(R.plurals.premium_trial, it, it) }
                Text(
                    listOfNotNull(trial, price).joinToString(" "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            saving?.let {
                Text(
                    stringResource(R.string.premium_saving, it),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun Subscribed(status: PremiumStatus, onManage: () -> Unit) {
    val date = status.expiresAt?.atZone(ZoneId.systemDefault())?.toLocalDate()
        ?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(stringResource(R.string.premium_active), style = MaterialTheme.typography.titleSmall)
            date?.let {
                Text(
                    stringResource(
                        if (status.autoRenewing) R.string.premium_renews_on else R.string.premium_active_until,
                        it
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    // Un administrateur a le droit sans abonnement : rien à gérer dans Google Play.
    if (status.state != null) {
        SecondaryButton(stringResource(R.string.premium_manage), onClick = onManage, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Notice(text: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(text, modifier = Modifier.padding(14.dp).fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun openManage(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PremiumPlans.manageUrl(context.packageName)))
    runCatching { context.startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
