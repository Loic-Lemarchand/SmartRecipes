package com.smartrecipes.mobile.kitchen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.importing.ImportImageStore
import com.smartrecipes.mobile.importing.ImportImageThumbnail
import com.smartrecipes.mobile.ui.components.CookingPot
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.mobile.ui.components.tintFor
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.CookingStatus
import kotlinx.coroutines.delay

object KitchenTestTags {
    const val CARD = "kitchen_card"
    const val POPUP = "kitchen_popup"
    const val POPUP_OPEN = "kitchen_popup_open"
    const val CHOICE_SUBMIT = "kitchen_choice_submit"
}

/** Carte de bibliothèque d'une recette en cuisson (ou ratée), même gabarit qu'une recette. */
@Composable
fun CookingCard(job: CookingJob, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tint = tintFor(job.id.toString())
    val failed = job.status == CookingStatus.FAILED
    // Même gabarit que les cartes de recettes de la bibliothèque (refonte 2026-12-13).
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 14.dp, bottomEnd = 14.dp),
        color = Color.Transparent,
        modifier = modifier.testTag(KitchenTestTags.CARD)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(COOKING_CARD_RATIO)
                    .clip(RoundedCornerShape(22.dp))
                    .background(tint.background),
                contentAlignment = Alignment.Center
            ) {
                if (failed || job.status == CookingStatus.CHOICE) {
                    Icon(
                        if (failed) Icons.Rounded.ErrorOutline else Icons.Rounded.Checklist,
                        contentDescription = null,
                        tint = tint.content,
                        modifier = Modifier.size(44.dp)
                    )
                } else {
                    CookingPot(size = 92.dp)
                }
            }
            Column(
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    job.previewTitle().asString(),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    when (job.status) {
                        CookingStatus.FAILED -> stringResource(R.string.job_failed)
                        CookingStatus.CHOICE ->
                            pluralStringResource(R.plurals.job_choice_card, job.choices.size, job.choices.size)
                        else -> stringResource(R.string.job_cooking_dots)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private const val COOKING_CARD_RATIO = 0.86f

/**
 * Page d'une recette en cuisson : marmite animée, durée écoulée, aperçu de la source. Quand la
 * recette est prête, la fiche s'ouvre d'elle-même ; en cas d'échec : réessayer ou supprimer.
 */
@Composable
fun KitchenScreen(
    onBack: () -> Unit,
    onReady: (recipeId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: KitchenViewModel = hiltViewModel()
) {
    val job by viewModel.job.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(job) {
        val current = job
        if (current != null) loaded = true
        if (current == null && loaded) onBack() // supprimée
        val readyRecipe = current?.recipeId?.takeIf { current.status in DONE }
        if (readyRecipe != null) {
            viewModel.markSeen()
            onReady(readyRecipe.toString())
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenHeader(
                title = stringResource(
                    when (job?.status) {
                        CookingStatus.FAILED -> R.string.job_failed
                        CookingStatus.CHOICE -> R.string.job_choice_title
                        else -> R.string.job_cooking
                    }
                ),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding().padding(top = 8.dp)
            )
        }
    ) { padding ->
        val current = job ?: return@Scaffold
        if (current.status == CookingStatus.CHOICE) {
            ChoiceContent(
                current,
                onImport = viewModel::choose,
                onDelete = viewModel::delete,
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (current.status == CookingStatus.FAILED) {
                FailedContent(current, onRetry = viewModel::retry, onDelete = viewModel::delete)
            } else {
                CookingContent(current)
            }
            SourcePreview(current)
        }
    }
}

@Composable
private fun CookingContent(job: CookingJob) {
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(job.createdAt) {
        while (true) {
            elapsed = (System.currentTimeMillis() - job.createdAt.toEpochMilli()) / 1000
            delay(1_000)
        }
    }
    CookingPot(size = 180.dp)
    Text(job.previewTitle().asString(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text(
        stringResource(R.string.job_cooking_detail),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.6f).padding(top = 4.dp))
    Text(
        "${elapsed}s",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun FailedContent(job: CookingJob, onRetry: () -> Unit, onDelete: () -> Unit) {
    Icon(
        Icons.Rounded.ErrorOutline,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(72.dp)
    )
    Text(job.previewTitle().asString(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text(job.failureMessage().asString(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    PrimaryButton(stringResource(R.string.job_retry), onClick = onRetry, modifier = Modifier.fillMaxWidth())
    SecondaryButton(stringResource(R.string.delete), onClick = onDelete, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun SourcePreview(job: CookingJob) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when (job.source) {
                    CookingSource.LINK -> stringResource(R.string.job_source_link)
                    CookingSource.TEXT -> stringResource(R.string.job_source_text)
                    CookingSource.IMAGES -> stringResource(R.string.job_source_images)
                    CookingSource.GENERATED -> stringResource(R.string.job_source_generated)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (job.source == CookingSource.IMAGES) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ImportImageStore.paths(job.input).forEach { path ->
                        ImportImageThumbnail(
                            path,
                            Modifier.size(PREVIEW_THUMB_WIDTH, PREVIEW_THUMB_HEIGHT).clip(RoundedCornerShape(10.dp)),
                            maxPx = 240
                        )
                    }
                }
            } else {
                Text(
                    job.input.lineSequence().take(PREVIEW_LINES).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = PREVIEW_LINES,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private const val PREVIEW_LINES = 8
private val PREVIEW_THUMB_WIDTH = 72.dp
private val PREVIEW_THUMB_HEIGHT = 96.dp
private val DONE = setOf(CookingStatus.READY, CookingStatus.SEEN)
private const val POPUP_MILLIS = 8_000L

/**
 * Fenêtre « recette prête » en haut de l'écran : glisse depuis le haut, se ferme seule au bout de
 * quelques secondes ; « Voir » ouvre la fiche (ou la page de la cuisson ratée).
 */
@Composable
fun KitchenPopup(
    onOpenRecipe: (String) -> Unit,
    onOpenKitchen: (String) -> Unit,
    modifier: Modifier = Modifier,
    openChoices: Boolean = false,
    shownJobId: String? = null,
    viewModel: KitchenPopupViewModel = hiltViewModel()
) {
    val latest by viewModel.announcement.collectAsStateWithLifecycle()
    // Choix à faire : déjà à l'écran, ou ouvert aussitôt ; sinon annoncé comme le reste.
    val direct = latest?.takeIf { it.choices > 0 && (openChoices || it.jobId.toString() == shownJobId) }
    LaunchedEffect(direct?.jobId) {
        direct?.let {
            viewModel.dismiss(it)
            onOpenKitchen(it.jobId.toString())
        }
    }
    val announcement = latest.takeIf { direct == null }
    KitchenPopupCard(announcement, viewModel::dismiss, onOpenRecipe, onOpenKitchen, modifier)
}

@Composable
private fun KitchenPopupCard(
    announcement: KitchenAnnouncement?,
    onDismiss: (KitchenAnnouncement) -> Unit,
    onOpenRecipe: (String) -> Unit,
    onOpenKitchen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var shown by remember { mutableStateOf<KitchenAnnouncement?>(null) }
    LaunchedEffect(announcement) {
        announcement?.let { shown = it }
        val current = announcement ?: return@LaunchedEffect
        delay(POPUP_MILLIS)
        onDismiss(current)
    }
    AnimatedVisibility(
        visible = announcement != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        val item = shown ?: return@AnimatedVisibility
        PopupCard(
            item = item,
            onOpen = {
                onDismiss(item)
                if (item.ready) item.recipeId?.let(onOpenRecipe) else onOpenKitchen(item.jobId.toString())
            },
            onClose = { onDismiss(item) }
        )
    }
}

@Composable
private fun PopupCard(item: KitchenAnnouncement, onOpen: () -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val toChoose = item.choices > 0
    val good = item.ready || toChoose
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (good) colors.primaryContainer else colors.errorContainer,
        contentColor = if (good) colors.onPrimaryContainer else colors.onErrorContainer,
        shadowElevation = 8.dp,
        modifier = Modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth()
            .testTag(KitchenTestTags.POPUP)
    ) {
        Row(
            Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(colors.surface.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    when {
                        toChoose -> Icons.Rounded.Checklist
                        item.ready -> Icons.Rounded.Check
                        else -> Icons.Rounded.ErrorOutline
                    },
                    contentDescription = null
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        toChoose -> pluralStringResource(R.plurals.job_choice_found, item.choices, item.choices)
                        item.ready -> stringResource(R.string.job_ready)
                        else -> stringResource(R.string.job_failed_long)
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    when {
                        toChoose -> stringResource(R.string.job_choice_prompt)
                        !item.ready -> item.failure?.asString().orEmpty()
                        item.analyzedLocally -> stringResource(R.string.job_ready_simplified, item.title.asString())
                        else -> item.title.asString()
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onOpen, modifier = Modifier.testTag(KitchenTestTags.POPUP_OPEN)) {
                Text(stringResource(if (toChoose) R.string.job_choice_action else R.string.view))
            }
            IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
