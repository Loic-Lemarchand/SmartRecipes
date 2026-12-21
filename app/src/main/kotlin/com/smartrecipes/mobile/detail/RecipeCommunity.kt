package com.smartrecipes.mobile.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.auth.AccountPrompt
import com.smartrecipes.mobile.community.CommunityBadge
import com.smartrecipes.mobile.community.CommunityMessages
import com.smartrecipes.mobile.community.CommunityRules
import com.smartrecipes.mobile.community.OfficialBadge
import com.smartrecipes.mobile.community.VerifiedBadge
import com.smartrecipes.mobile.community.authorLabel
import com.smartrecipes.mobile.community.ratingValue
import com.smartrecipes.mobile.community.starsLabel
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.community.FamilyVariant
import com.smartrecipes.shared.domain.community.MyPublication
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.PublishQuota
import com.smartrecipes.shared.domain.community.ReviewNote
import com.smartrecipes.shared.domain.repository.ProfileRepository
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Carte « Communauté » de la fiche : état de la publication, limite, publication en cours. */
data class CommunityCardState(
    val loading: Boolean = true,
    /** Hors ligne ou erreur : l'état n'a pas pu être lu. */
    val unavailable: Boolean = false,
    val publication: MyPublication? = null,
    val quota: PublishQuota? = null,
    val publishing: Boolean = false,
    /** Fenêtre pseudo + règles ouverte (premier « Publier »). */
    val askPseudo: Boolean = false,
    val savingPseudo: Boolean = false,
    val pseudoError: UiText? = null,
    /** Remarques de l'IA renvoyées par la dernière publication de cette session. */
    val lastNotes: List<ReviewNote> = emptyList()
)

/** Sous-menu « Variantes » : recettes publiques du même plat. */
sealed interface VariantsUi {
    data object Closed : VariantsUi
    data object Loading : VariantsUi
    data class Ready(val familyTitle: String?, val variants: List<FamilyVariant>) : VariantsUi
    data class Failed(val message: UiText) : VariantsUi
}

/** Publication d'une recette privée (community.md §4) ; même argument de navigation que la fiche. */
@HiltViewModel
class RecipeCommunityViewModel @Inject constructor(
    observeRecipe: ObserveRecipe,
    profiles: ProfileRepository,
    private val community: CommunityRepository,
    private val rules: CommunityRules,
    private val accountPrompt: AccountPrompt,
    savedState: SavedStateHandle
) : ViewModel() {

    private val recipeId: UUID = UUID.fromString(requireNotNull(savedState["recipeId"]))

    private val recipe = observeRecipe(recipeId).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val pseudo: StateFlow<String> = profiles.observeProfile()
        .map { it?.username.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _state = MutableStateFlow(CommunityCardState())
    val state: StateFlow<CommunityCardState> = _state.asStateFlow()

    private val _variants = MutableStateFlow<VariantsUi>(VariantsUi.Closed)
    val variants: StateFlow<VariantsUi> = _variants.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    init {
        // Communauté coupée : aucun appel au serveur à l'ouverture d'une fiche.
        if (FeatureFlags.COMMUNITY_IN_APP) refresh()
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun refresh() {
        _state.update { it.copy(loading = true, unavailable = false) }
        viewModelScope.launch {
            try {
                // coroutineScope : l'échec d'un des deux appels (hors ligne) est relancé ici et
                // attrapé ; un `async` lancé directement dans viewModelScope faisait planter l'app
                // à l'ouverture d'une fiche sans réseau.
                val (publication, quota) = coroutineScope {
                    val publication = async { community.myPublication(recipeId) }
                    val quota = async { community.myQuota() }
                    publication.await() to quota.await()
                }
                _state.update { it.copy(loading = false, publication = publication, quota = quota) }
            } catch (_: CommunityException) {
                _state.update { it.copy(loading = false, unavailable = true) }
            }
        }
    }

    /** « Publier » : pseudo et règles d'abord si besoin. */
    fun publish() {
        if (_state.value.publishing) return
        if (!accountPrompt.requireAccount(R.string.account_required_publish)) return
        if (pseudo.value.isBlank() || !rules.accepted) {
            _state.update { it.copy(askPseudo = true, pseudoError = null) }
            return
        }
        launchPublish()
    }

    fun dismissPseudo() = _state.update { it.copy(askPseudo = false, pseudoError = null) }

    fun confirmPseudo(value: String) {
        if (_state.value.savingPseudo) return
        _state.update { it.copy(savingPseudo = true, pseudoError = null) }
        viewModelScope.launch {
            try {
                if (value != pseudo.value) community.setPseudo(value)
                rules.accept()
                _state.update { it.copy(savingPseudo = false, askPseudo = false) }
                launchPublish()
            } catch (e: CommunityException) {
                _state.update { it.copy(savingPseudo = false, pseudoError = CommunityMessages.of(e.error)) }
            }
        }
    }

    private fun launchPublish() {
        val r = recipe.value ?: return
        _state.update { it.copy(publishing = true) }
        viewModelScope.launch {
            try {
                val outcome = community.publish(r.id, r.updatedAt)
                val publication = runCatching { community.myPublication(recipeId) }.getOrNull()
                _state.update {
                    it.copy(
                        publishing = false,
                        publication = publication ?: it.publication,
                        quota = outcome.quota,
                        unavailable = false,
                        lastNotes = outcome.notes
                    )
                }
                _message.value = CommunityMessages.published(outcome)
            } catch (e: CommunityException) {
                _state.update { it.copy(publishing = false, askPseudo = e.error == CommunityError.PseudoRequired) }
                if (e.error != CommunityError.PseudoRequired) _message.value = CommunityMessages.of(e.error)
                if (e.error is CommunityError.PublishLimit) refresh()
            }
        }
    }

    fun openVariants() {
        _variants.value = VariantsUi.Loading
        viewModelScope.launch {
            _variants.value = try {
                // Titre du téléphone : la recette n'est peut-être pas encore envoyée, ou a été renommée.
                val list = community.recipeVariants(recipeId, recipe.value?.title)
                val family = list.firstOrNull { !it.related }?.familyTitle ?: _state.value.publication?.familyTitle
                VariantsUi.Ready(family, list)
            } catch (e: CommunityException) {
                VariantsUi.Failed(CommunityMessages.of(e.error))
            }
        }
    }

    fun closeVariants() {
        _variants.value = VariantsUi.Closed
    }
}

/**
 * Carte « Communauté » en bas de la fiche (refonte du 2026-12-19) : pastille basilic, titre, état de la
 * publication en pilule colorée ; « Publier » en bouton plein, « Voir la fiche publique » une fois publiée.
 */
@Composable
fun CommunityCard(
    state: CommunityCardState,
    outdated: Boolean,
    onPublish: () -> Unit,
    onVariants: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPublic: (UUID) -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(colors.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Groups, contentDescription = null, tint = colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.community_card_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.community_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                if (state.loading) AiSpinner(size = 18.dp)
            }
            val publication = state.publication
            when {
                state.publishing -> AiThinking(
                    messages = listOf(
                        stringResource(R.string.publish_progress_1),
                        stringResource(R.string.publish_progress_2),
                        stringResource(R.string.publish_progress_3)
                    ),
                    size = 56.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                state.unavailable -> {
                    Text(
                        stringResource(R.string.community_error_network),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                state.loading -> Unit
                publication == null -> {
                    Text(
                        stringResource(R.string.publish_explain),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                    QuotaLine(state.quota)
                    PrimaryButton(
                        text = stringResource(R.string.publish),
                        onClick = onPublish,
                        enabled = state.quota?.allowed != false,
                        icon = Icons.Rounded.Public,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = onVariants) { Text(stringResource(R.string.public_other_versions)) }
                }
                else -> PublishedContent(publication, state, outdated, onPublish, onVariants, onOpenPublic)
            }
        }
    }
}

@Composable
private fun PublishedContent(
    publication: MyPublication,
    state: CommunityCardState,
    outdated: Boolean,
    onPublish: () -> Unit,
    onVariants: () -> Unit,
    onOpenPublic: (UUID) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val rejected = publication.latestStatus == PublicationStatus.AI_REJECTED ||
        publication.latestStatus == PublicationStatus.REJECTED
    val (pillBackground, pillContent) = when {
        publication.hidden || rejected -> colors.errorContainer to colors.onErrorContainer
        publication.latestStatus == PublicationStatus.VERIFIED -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CommunityBadge(CommunityMessages.status(publication).asString(), pillBackground, pillContent)
        CommunityMessages.statusDetail(publication)?.let {
            Text(it.asString(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
    val rating = publication.ratingAvg?.takeIf { publication.ratingCount > 0 }
        ?.let { "★ ${ratingValue(it)} (${publication.ratingCount})" }
    val versions = publication.variantCount.takeIf { it > 1 }
        ?.let { pluralStringResource(R.plurals.public_versions_count, it, it) }
    listOfNotNull(rating, versions).takeIf { it.isNotEmpty() }?.let {
        Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    val notes = state.lastNotes.ifEmpty { publication.notes }
    if (notes.isNotEmpty()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (rejected) colors.errorContainer else colors.surfaceContainer)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                stringResource(if (rejected) R.string.publish_to_fix else R.string.publish_ai_suggestions),
                style = MaterialTheme.typography.labelLarge,
                color = if (rejected) colors.onErrorContainer else colors.onSurface
            )
            notes.forEach { note ->
                Text(
                    "• ${note.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (rejected) colors.onErrorContainer else colors.onSurfaceVariant
                )
            }
        }
    }
    val canResend = outdated || rejected
    if (canResend) QuotaLine(state.quota)
    if (canResend && !publication.hidden) {
        PrimaryButton(
            text = stringResource(if (rejected && !outdated) R.string.publish_resend else R.string.publish_update),
            onClick = onPublish,
            enabled = state.quota?.allowed != false,
            modifier = Modifier.fillMaxWidth()
        )
    }
    Column {
        if (!publication.hidden && !rejected) {
            TextButton(onClick = { onOpenPublic(publication.variantId) }) {
                Text(stringResource(R.string.publish_open_public))
            }
        }
        TextButton(onClick = onVariants) { Text(stringResource(R.string.public_other_versions)) }
    }
}

@Composable
private fun QuotaLine(quota: PublishQuota?) {
    quota ?: return
    Text(
        CommunityMessages.quota(quota).asString(),
        style = MaterialTheme.typography.labelMedium,
        color = if (quota.allowed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
    )
}

/** Sous-menu « Variantes » : simple liste des recettes publiques du même plat ; une ligne ouvre sa fiche. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VariantsSheet(ui: VariantsUi, onDismiss: () -> Unit, onOpen: (UUID) -> Unit = {}) {
    if (ui == VariantsUi.Closed) return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val title = (ui as? VariantsUi.Ready)?.familyTitle
            Text(
                title?.let { stringResource(R.string.variants_of, it) }
                    ?: stringResource(R.string.public_other_versions),
                style = MaterialTheme.typography.titleLarge
            )
            when (ui) {
                VariantsUi.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    AiSpinner(size = 40.dp)
                }
                is VariantsUi.Failed -> Text(ui.message.asString(), color = MaterialTheme.colorScheme.error)
                is VariantsUi.Ready -> VariantsList(ui.variants, onOpen)
                VariantsUi.Closed -> Unit
            }
        }
    }
}

/** Variantes du plat, puis celles des plats proches sous leur propre intitulé (avec le nom du plat). */
@Composable
private fun VariantsList(variants: List<FamilyVariant>, onOpen: (UUID) -> Unit) {
    val (related, same) = variants.partition { it.related }
    if (same.isEmpty()) {
        Text(
            stringResource(R.string.variants_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (variants.isEmpty()) return
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.heightIn(max = 520.dp)) {
        items(same, key = { it.variantId.toString() }) { variant ->
            VariantRow(variant, onClick = { onOpen(variant.variantId) })
        }
        if (related.isNotEmpty()) {
            item(key = "related_header") {
                Text(
                    stringResource(R.string.variants_related),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            // Clé préfixée : une clé en double ferait planter la liste.
            items(related, key = { "r_${it.variantId}" }) { variant ->
                VariantRow(variant, showFamily = true, onClick = { onOpen(variant.variantId) })
            }
        }
    }
}

@Composable
private fun VariantRow(variant: FamilyVariant, showFamily: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, color = Color.Transparent) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
        ) {
            RecipeThumb(
                seed = variant.variantId.toString(),
                imagePath = communityImage(variant.thumbPath ?: variant.imagePath),
                modifier = Modifier.size(56.dp),
                iconSize = 22.dp,
                cornerRadius = 14.dp
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    variant.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(
                    if (showFamily) variant.familyTitle else "",
                    authorLabel(variant.authorPseudo, variant.mine),
                    starsLabel(variant.ratingAvg, variant.ratingCount)
                )
                    .filter { it.isNotEmpty() }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (variant.official) OfficialBadge()
                    VerifiedBadge(variant.verified)
                }
            }
        }
    }
}
