package com.smartrecipes.mobile.community

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.detail.VariantsSheet
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.TopScrim
import com.smartrecipes.shared.config.SiteLinks
import com.smartrecipes.shared.domain.community.PublicRecipe
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.ReportReason

private const val MAX_STARS = 5
private const val MAX_SERVINGS = 50

/**
 * Fiche publique d'une variante (community.md §4). Refonte du 2026-12-19, au gabarit de la fiche d'une
 * recette à soi : grande photo, feuille arrondie posée dessus, portions réglables, étapes en frise.
 * Signaler et masquer l'auteur sont rangés dans le menu « ⋯ » ; une seule entrée « Autres versions ».
 */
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
    var reportDialog by rememberSaveable { mutableStateOf(false) }
    var blockDialog by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.authorBlocked) { if (state.authorBlocked) onBack() }
    val recipe = state.recipe
    // Portions affichées : celles de la recette tant que l'utilisateur n'a rien changé.
    var servings by rememberSaveable(recipe?.versionId) { mutableIntStateOf(recipe?.content?.servings ?: 0) }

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
                    item(key = "photo") { Hero(recipe) }
                    item(key = "summary") {
                        Summary(
                            recipe = recipe,
                            rating = state.rating,
                            onRate = viewModel::rate,
                            onVariants = viewModel::openVariants,
                            modifier = Modifier.offset(y = (-28).dp)
                        )
                    }
                    publicContentItems(
                        content = recipe.content,
                        servings = servings.takeIf { it > 0 },
                        onServings = { servings = it.coerceIn(1, MAX_SERVINGS) }
                    )
                }
                state.error != null -> Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp)) {
                    ErrorState(state.error!!, onRetry = viewModel::load)
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AiSpinner(size = 48.dp) }
            }
            TopActions(
                recipe = recipe,
                onBack = onBack,
                onShare = { recipe?.let { shareRecipe(context, it) } },
                onReport = { reportDialog = true },
                onBlock = { blockDialog = true }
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
private fun Hero(recipe: PublicRecipe) {
    val path = recipe.imagePath ?: recipe.content.thumbPath
    Box(Modifier.fillMaxWidth().height(if (path != null) HERO_HEIGHT else HERO_HEIGHT_EMPTY)) {
        RecipeThumb(
            seed = recipe.familyId.toString(),
            imagePath = communityImage(path),
            iconSize = 72.dp,
            cornerRadius = 0.dp,
            modifier = Modifier.fillMaxSize()
        )
        if (path != null) TopScrim()
    }
}

/** Retour à gauche ; partager et « ⋯ » (signaler, masquer l'auteur) à droite, posés sur la photo. */
@Composable
private fun TopActions(
    recipe: PublicRecipe?,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircleIconButton(
            Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.back),
            onClick = onBack,
            bordered = false
        )
        Box(Modifier.weight(1f))
        if (recipe == null) return@Row
        CircleIconButton(
            Icons.Rounded.Share,
            contentDescription = stringResource(R.string.public_share),
            onClick = onShare,
            bordered = false
        )
        if (!recipe.mine) {
            Box {
                CircleIconButton(
                    Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.more_actions),
                    onClick = { menu = true },
                    bordered = false
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(if (recipe.reported) R.string.public_reported else R.string.report))
                        },
                        leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                        enabled = !recipe.reported,
                        onClick = {
                            menu = false
                            onReport()
                        }
                    )
                    if (recipe.authorPseudo != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.block_author)) },
                            leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                            onClick = {
                                menu = false
                                onBlock()
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Summary(
    recipe: PublicRecipe,
    rating: Boolean,
    onRate: (Int) -> Unit,
    onVariants: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(colors.surface)
            .padding(start = ScreenPadding, end = ScreenPadding, top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (recipe.official) OfficialBadge()
            when (recipe.status) {
                PublicationStatus.VERIFIED -> VerifiedBadge(true)
                PublicationStatus.UNVERIFIED -> VerifiedBadge(false)
                else -> CommunityBadge(statusShort(recipe.status), colors.errorContainer, colors.onErrorContainer)
            }
        }
        Text(recipe.content.title, style = MaterialTheme.typography.headlineLarge)
        AuthorRow(recipe)
        val origin = listOfNotNull(
            sourceLine(recipe),
            recipe.content.imageCredit?.let { photoCredit(it.author, it.license, it.url) }
        )
        if (origin.isNotEmpty()) {
            Text(
                origin.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        if (recipe.content.tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                recipe.content.tags.forEach { tag ->
                    CommunityBadge(
                        tag.replaceFirstChar { it.uppercase() },
                        colors.surfaceContainer,
                        colors.onSurfaceVariant
                    )
                }
            }
        }
        if (!recipe.mine) RatingCard(recipe, rating, onRate)
        OtherVersions(recipe.variantCount, onVariants)
    }
}

/** Pastille de l'auteur (son initiale), « par @lea », puis la note moyenne. */
@Composable
private fun AuthorRow(recipe: PublicRecipe) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val initial = (recipe.authorPseudo?.firstOrNull() ?: '?').uppercaseChar().toString()
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(colors.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(initial, style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
        }
        Text(
            authorLabel(recipe.authorPseudo, recipe.mine),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f, fill = false)
        )
        recipe.ratingAvg?.takeIf { recipe.ratingCount > 0 }?.let { average ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Star,
                    contentDescription = null,
                    tint = colors.tertiary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    "${ratingValue(average)} (${recipe.ratingCount})",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Note de l'utilisateur, directement en étoiles. Avant l'ajout à ses recettes, les étoiles restent
 * visibles mais grisées, avec la raison dessous.
 */
@Composable
private fun RatingCard(recipe: PublicRecipe, busy: Boolean, onRate: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val enabled = recipe.canRate && !busy
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        if (recipe.myStars != null) R.string.public_your_rating else R.string.public_rate_it
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                if (busy) AiSpinner(size = 20.dp)
            }
            Row {
                for (n in 1..MAX_STARS) {
                    val filled = n <= (recipe.myStars ?: 0)
                    IconButton(onClick = { onRate(n) }, enabled = enabled) {
                        Icon(
                            if (filled) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = pluralStringResource(R.plurals.public_stars, n, n),
                            tint = if (enabled || filled) colors.tertiary else colors.outline,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
            if (!recipe.canRate) {
                Text(
                    stringResource(R.string.public_add_to_rate),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

/** Seule entrée vers les autres versions du même plat (et des plats proches). */
@Composable
private fun OtherVersions(count: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Layers, contentDescription = null, tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.public_other_versions), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (count > 1) {
                        pluralStringResource(R.plurals.public_versions_count, count, count)
                    } else {
                        stringResource(R.string.public_versions_none)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** Lien vers la fiche sur le site, avec le titre, pour l'envoyer à quelqu'un. */
private fun shareRecipe(context: Context, recipe: PublicRecipe) {
    val link = "${SiteLinks.SITE}/app/community/${recipe.variantId}"
    val text = context.getString(R.string.public_share_text, recipe.content.title, link)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, recipe.content.title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.public_share)))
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
private val HERO_HEIGHT = 340.dp
private val HERO_HEIGHT_EMPTY = 220.dp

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
