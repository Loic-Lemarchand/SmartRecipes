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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.community.CommunityBadge
import com.smartrecipes.mobile.community.CommunityMessages
import com.smartrecipes.mobile.community.CommunityRules
import com.smartrecipes.mobile.community.VerifiedBadge
import com.smartrecipes.mobile.community.authorLabel
import com.smartrecipes.mobile.community.starsLabel
import com.smartrecipes.mobile.photos.communityImage
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.RecipeThumb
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
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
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
    val pseudoError: String? = null,
    /** Remarques de l'IA renvoyées par la dernière publication de cette session. */
    val lastNotes: List<ReviewNote> = emptyList()
)

/** Sous-menu « Variantes » : recettes publiques du même plat. */
sealed interface VariantsUi {
    data object Closed : VariantsUi
    data object Loading : VariantsUi
    data class Ready(val familyTitle: String?, val variants: List<FamilyVariant>) : VariantsUi
    data class Failed(val message: String) : VariantsUi
}

/** Publication d'une recette privée (community.md §4) ; même argument de navigation que la fiche. */
@HiltViewModel
class RecipeCommunityViewModel @Inject constructor(
    observeRecipe: ObserveRecipe,
    profiles: ProfileRepository,
    private val community: CommunityRepository,
    private val rules: CommunityRules,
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

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refresh()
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
                val list = community.recipeVariants(recipeId)
                VariantsUi.Ready(list.firstOrNull()?.familyTitle ?: _state.value.publication?.familyTitle, list)
            } catch (e: CommunityException) {
                VariantsUi.Failed(CommunityMessages.of(e.error))
            }
        }
    }

    fun closeVariants() {
        _variants.value = VariantsUi.Closed
    }
}

/** Carte « Communauté » en bas de la fiche. */
@Composable
fun CommunityCard(
    state: CommunityCardState,
    outdated: Boolean,
    onPublish: () -> Unit,
    onVariants: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Groups, contentDescription = null, tint = colors.primary)
                Text("Communauté", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (state.loading) AiSpinner(size = 18.dp)
            }
            val publication = state.publication
            when {
                state.publishing -> AiThinking(
                    messages = listOf(
                        "L’IA relit votre recette…",
                        "Recherche des recettes du même plat…",
                        "Préparation de la version publique…"
                    ),
                    size = 56.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                state.unavailable -> {
                    Text(
                        "Connexion nécessaire pour la communauté.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    TextButton(onClick = onRetry) { Text("Réessayer") }
                }
                state.loading -> Unit
                publication == null -> {
                    Text(
                        "Partagez cette recette : l’IA la relit, puis 3 membres la vérifient avant qu’elle soit " +
                            "visible de tous. Votre recette reste privée ; c’est une copie qui est publiée.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    QuotaLine(state.quota)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(onClick = onPublish, enabled = state.quota?.allowed != false) {
                            Text("Publier")
                        }
                        TextButton(onClick = onVariants) { Text("Variantes") }
                    }
                }
                else -> PublishedContent(publication, state, outdated, onPublish, onVariants)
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
    onVariants: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val rejected = publication.latestStatus == PublicationStatus.AI_REJECTED ||
        publication.latestStatus == PublicationStatus.REJECTED
    val dot = when {
        publication.hidden || rejected -> colors.error
        publication.latestStatus == PublicationStatus.VERIFIED -> colors.primary
        else -> colors.tertiary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Text(CommunityMessages.status(publication), style = MaterialTheme.typography.labelLarge)
    }
    CommunityMessages.statusDetail(publication)?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    val rating = publication.ratingAvg?.takeIf { publication.ratingCount > 0 }
        ?.let { " · ★ ${"%.1f".format(Locale.FRENCH, it)} (${publication.ratingCount})" }.orEmpty()
    val variants = if (publication.variantCount > 1) "${publication.variantCount} variantes" else "1 variante"
    Text(
        "Plat « ${publication.familyTitle} » · $variants$rating",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant
    )
    val notes = state.lastNotes.ifEmpty { publication.notes }
    if (notes.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (rejected) "À corriger" else "Suggestions de l’IA",
                style = MaterialTheme.typography.labelMedium,
                color = if (rejected) colors.error else colors.onSurfaceVariant
            )
            notes.forEach { note ->
                Text("• ${note.message}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    val canResend = outdated || rejected
    if (canResend) QuotaLine(state.quota)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (canResend && !publication.hidden) {
            FilledTonalButton(onClick = onPublish, enabled = state.quota?.allowed != false) {
                Text(if (rejected && !outdated) "Renvoyer" else "Mettre à jour la version publique")
            }
        }
        TextButton(onClick = onVariants) { Text("Variantes") }
    }
}

@Composable
private fun QuotaLine(quota: PublishQuota?) {
    quota ?: return
    Text(
        CommunityMessages.quota(quota),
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
            Text(title?.let { "Variantes · $it" } ?: "Variantes", style = MaterialTheme.typography.titleLarge)
            when (ui) {
                VariantsUi.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    AiSpinner(size = 40.dp)
                }
                is VariantsUi.Failed -> Text(ui.message, color = MaterialTheme.colorScheme.error)
                is VariantsUi.Ready -> if (ui.variants.isEmpty()) {
                    Text(
                        "Aucune recette publique de ce plat pour l’instant.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.heightIn(max = 520.dp)
                    ) {
                        items(ui.variants, key = { it.variantId.toString() }) { variant ->
                            VariantRow(variant, onClick = { onOpen(variant.variantId) })
                        }
                    }
                }
                VariantsUi.Closed -> Unit
            }
        }
    }
}

@Composable
private fun VariantRow(variant: FamilyVariant, onClick: () -> Unit) {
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
                    authorLabel(variant.authorPseudo, variant.mine),
                    starsLabel(variant.ratingAvg, variant.ratingCount)
                )
                    .filter { it.isNotEmpty() }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (variant.official) {
                        CommunityBadge(
                            "Officielle",
                            colors.primaryContainer,
                            colors.onPrimaryContainer
                        )
                    }
                    VerifiedBadge(variant.verified)
                }
            }
        }
    }
}
