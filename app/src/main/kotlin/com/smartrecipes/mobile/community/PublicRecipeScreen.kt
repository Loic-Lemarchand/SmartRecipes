package com.smartrecipes.mobile.community

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.detail.VariantsSheet
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.shared.domain.community.PublicRecipe
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.ReportReason

private const val MAX_STARS = 5

/** Fiche publique d'une variante (community.md §4). */
@Composable
fun PublicRecipeScreen(
    onBack: () -> Unit,
    onOpenCopy: (String) -> Unit,
    onOpenVariant: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PublicRecipeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val variants by viewModel.variants.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }
    var rateDialog by rememberSaveable { mutableStateOf(false) }
    var reportDialog by rememberSaveable { mutableStateOf(false) }
    var blockDialog by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.authorBlocked) { if (state.authorBlocked) onBack() }
    val recipe = state.recipe

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            // Aussi sur ses propres recettes publiées (signalé le 2026-12-19 : toutes les recettes publiques
            // de Loïc étaient « à lui », donc sans aucun bouton, impossibles à ajouter ou à cuisiner).
            if (recipe != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    val copy = state.copyId
                    val addLabel = if (recipe.mine) R.string.public_add_copy else R.string.public_add
                    PrimaryButton(
                        text = stringResource(if (copy != null) R.string.public_open_copy else addLabel),
                        onClick = { if (copy != null) onOpenCopy(copy) else viewModel.save() },
                        loading = state.saving,
                        icon = if (copy != null) null else Icons.Rounded.Add,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = ScreenPadding, vertical = 14.dp)
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                recipe != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        RecipeThumb(
                            seed = recipe.familyId.toString(),
                            imagePath = communityImage(recipe.imagePath ?: recipe.content.thumbPath),
                            iconSize = 72.dp,
                            cornerRadius = 0.dp,
                            modifier = Modifier.fillMaxWidth().height(260.dp)
                        )
                    }
                    item {
                        Header(
                            recipe = recipe,
                            onVariants = viewModel::openVariants,
                            onRate = { rateDialog = true },
                            onReport = { reportDialog = true },
                            onBlock = { blockDialog = true },
                            modifier = Modifier.offset(y = (-24).dp)
                        )
                    }
                    publicContentItems(recipe.content)
                }
                state.error != null -> Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp)) {
                    ErrorState(state.error!!, onRetry = viewModel::load)
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            CircleIconButton(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
                bordered = false,
                modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 8.dp)
            )
        }
    }

    VariantsSheet(
        ui = variants,
        onDismiss = viewModel::closeVariants,
        onOpen = { id ->
            viewModel.closeVariants()
            if (id != recipe?.variantId) onOpenVariant(id.toString())
        }
    )
    if (rateDialog && recipe != null) {
        RateDialog(initial = recipe.myStars ?: 0, onRate = {
            rateDialog = false
            viewModel.rate(it)
        }, onDismiss = { rateDialog = false })
    }
    if (blockDialog && recipe?.authorPseudo != null) {
        AlertDialog(
            onDismissRequest = { blockDialog = false },
            title = { Text(stringResource(R.string.block_author_title, recipe.authorPseudo!!)) },
            text = { Text(stringResource(R.string.block_author_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    blockDialog = false
                    viewModel.blockAuthor()
                }) { Text(stringResource(R.string.block_author_confirm)) }
            },
            dismissButton = { TextButton(onClick = { blockDialog = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (reportDialog) {
        ReportDialog(onReport = { reason, note ->
            reportDialog = false
            viewModel.report(reason, note)
        }, onDismiss = { reportDialog = false })
    }
}

@Composable
private fun Header(
    recipe: PublicRecipe,
    onVariants: () -> Unit,
    onRate: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(colors.surface)
            .padding(start = ScreenPadding, end = ScreenPadding, top = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val dish = stringResource(R.string.public_dish, recipe.familyTitle)
        val variants = if (recipe.variantCount > 1) " · " + variantsLabel(recipe.variantCount) else ""
        Text(
            dish + variants,
            style = MaterialTheme.typography.labelLarge,
            color = colors.primary,
            modifier = Modifier.clickable(onClick = onVariants)
        )
        Text(recipe.content.title, style = MaterialTheme.typography.headlineMedium)
        val meta = listOf(
            authorLabel(recipe.authorPseudo, recipe.mine),
            starsLabel(recipe.ratingAvg, recipe.ratingCount)
        )
            .filter { it.isNotEmpty() }.joinToString(" · ")
        Text(meta, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (recipe.official) {
                CommunityBadge(
                    stringResource(R.string.public_official),
                    colors.primaryContainer,
                    colors.onPrimaryContainer
                )
            }
            when (recipe.status) {
                PublicationStatus.VERIFIED -> VerifiedBadge(true)
                PublicationStatus.UNVERIFIED -> VerifiedBadge(false)
                else -> CommunityBadge(statusShort(recipe.status), colors.errorContainer, colors.onErrorContainer)
            }
        }
        sourceLine(
            recipe
        )?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        recipe.content.imageCredit?.let { credit ->
            Text(
                photoCredit(credit.author, credit.license, credit.url),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        if (recipe.content.tags.isNotEmpty()) {
            Text(
                recipe.content.tags.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        ) {
            if (!recipe.mine) {
                SecondaryButton(
                    if (recipe.myStars != null) {
                        stringResource(R.string.public_my_rating, recipe.myStars!!)
                    } else {
                        stringResource(R.string.rate)
                    },
                    onClick = onRate,
                    enabled = recipe.canRate
                )
            }
            SecondaryButton(stringResource(R.string.public_variants), onClick = onVariants)
            if (!recipe.mine) {
                IconButton(onClick = onReport, enabled = !recipe.reported, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(Icons.Outlined.Flag, contentDescription = stringResource(R.string.report))
                }
                if (recipe.authorPseudo != null) {
                    IconButton(onClick = onBlock, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(Icons.Outlined.Block, contentDescription = stringResource(R.string.block_author))
                    }
                }
            }
        }
        if (!recipe.mine && !recipe.canRate) {
            Text(
                stringResource(R.string.public_add_to_rate),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun statusShort(status: PublicationStatus): String = stringResource(
    when (status) {
        PublicationStatus.AI_REJECTED -> R.string.community_status_ai_rejected
        PublicationStatus.REJECTED -> R.string.public_status_rejected
        PublicationStatus.HIDDEN -> R.string.public_status_hidden
        else -> R.string.public_status_pending
    }
)

/** « D'après marmiton.org », « Inventée par l'IA ». */
@Composable
private fun sourceLine(recipe: PublicRecipe): String? {
    val source = recipe.content.sourceName ?: recipe.content.sourceUrl?.let(::hostOf)
    return when {
        source != null && (source.contains("Inventée", true) || source.contains("Invented", true)) ->
            stringResource(R.string.public_invented)
        source != null -> stringResource(R.string.detail_source, source)
        recipe.content.origin == "IMPORTED" -> stringResource(R.string.public_imported)
        else -> null
    }
}

private fun hostOf(url: String): String? = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()

@Composable
private fun RateDialog(initial: Int, onRate: (Int) -> Unit, onDismiss: () -> Unit) {
    var stars by rememberSaveable { mutableIntStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.public_your_rating)) },
        text = {
            Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                for (n in 1..MAX_STARS) {
                    IconButton(onClick = { stars = n }) {
                        Icon(
                            if (n <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = pluralStringResource(R.plurals.public_stars, n, n),
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRate(stars) }, enabled = stars > 0) { Text(stringResource(R.string.rate)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun ReportDialog(onReport: (ReportReason, String?) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    val labels = listOf(
        ReportReason.COPYRIGHT to stringResource(R.string.report_copyright),
        ReportReason.DANGEROUS to stringResource(R.string.report_dangerous),
        ReportReason.INAPPROPRIATE to stringResource(R.string.report_inappropriate),
        ReportReason.SPAM to stringResource(R.string.report_spam),
        ReportReason.OTHER to stringResource(R.string.report_other)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column {
                labels.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(reason == value, role = Role.RadioButton) { reason = value },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = reason == value, onClick = null)
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(MAX_NOTE) },
                    label = { Text(stringResource(R.string.report_note)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                reason?.let { onReport(it, note) }
            }, enabled = reason != null) { Text(stringResource(R.string.report)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

private const val MAX_NOTE = 500

/**
 * « Photo : Ann · CC0 (Openverse) », « Photo : Ludovic Péron · CC BY-SA 3.0 (Wikimedia Commons) » :
 * crédit d'une photo libre ; la source se lit dans le lien gardé avec la photo ([url]).
 */
@Composable
internal fun photoCredit(author: String?, license: String?, url: String?): String {
    val who = author?.takeIf { it.isNotBlank() } ?: stringResource(R.string.photo_credit_unknown)
    val licence = license?.takeIf { it.isNotBlank() }?.uppercase()
    val source = if (url?.contains("wikimedia.org") == true) "Wikimedia Commons" else "Openverse"
    return stringResource(R.string.photo_credit, if (licence != null) "$who · $licence" else who, source)
}
