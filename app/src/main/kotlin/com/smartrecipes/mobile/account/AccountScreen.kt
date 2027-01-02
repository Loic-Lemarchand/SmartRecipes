package com.smartrecipes.mobile.account

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.BuildConfig
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.ai.AiQuotaLine
import com.smartrecipes.mobile.auth.AccountPrompt
import com.smartrecipes.mobile.community.CommunityMessages
import com.smartrecipes.mobile.community.PseudoDialog
import com.smartrecipes.mobile.fridge.PantryPrefs
import com.smartrecipes.mobile.pinned.AfterCookingCard
import com.smartrecipes.mobile.pinned.PinnedViewModel
import com.smartrecipes.mobile.pricing.PriceAdjustCard
import com.smartrecipes.mobile.pricing.Prices
import com.smartrecipes.mobile.safety.BlockedAuthors
import com.smartrecipes.mobile.ui.components.Hints
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.domain.ai.AiQuotaMeter
import com.smartrecipes.shared.domain.ai.AiQuotaState
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.repository.AuthRepository
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.auth.Auth
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountUiState(
    val email: String? = null,
    val signingOut: Boolean = false,
    val editingPseudo: Boolean = false,
    val savingPseudo: Boolean = false,
    val pseudoError: com.smartrecipes.shared.i18n.UiText? = null
)

/** Réglages : compte, pseudo public, mode IA avancée, appareils connectés, déconnexion. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val auth: Auth,
    profiles: ProfileRepository,
    private val authRepository: AuthRepository,
    private val community: CommunityRepository,
    private val aiMode: AiMode,
    private val accountPrompt: AccountPrompt,
    private val blockedAuthors: BlockedAuthors,
    private val preferences: PreferencesRepository,
    private val pantry: PantryPrefs,
    private val prices: Prices,
    private val quotaMeter: AiQuotaMeter
) : ViewModel() {

    /** Quota d'IA du jour (limite gratuite). */
    val aiQuota: StateFlow<AiQuotaState?> = quotaMeter.state

    fun today(): java.time.LocalDate = quotaMeter.today()

    /** « Mon frigo dans les courses » : ce qui est dans Mon frigo n'est pas ajouté à la liste. */
    val useFridge: StateFlow<Boolean> = pantry.enabled

    fun setUseFridge(enabled: Boolean) = pantry.setEnabled(enabled)

    /** « Mes prix par rapport à la moyenne », en pour cent (réglage de l'appareil). */
    val priceAdjust: StateFlow<Int> = prices.adjustPercent

    fun setPriceAdjust(percent: Int) = prices.setAdjustPercent(percent)

    /** Régimes et allergies du foyer (filtre « Pour mon foyer » de la bibliothèque), suivis avec le compte. */
    val householdDiets: StateFlow<Set<DietFlag>> = preferences.observePreferences()
        .map { it.dietFlags }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setHouseholdDiets(diets: Set<DietFlag>) {
        viewModelScope.launch {
            val current = preferences.observePreferences().first()
            if (current.dietFlags != diets) {
                preferences.update(current.copy(dietFlags = diets, updatedAt = Instant.now()))
            }
        }
    }

    /** Auteurs masqués dans la communauté (réaffichables ici). */
    val blockedCount: StateFlow<Int> = blockedAuthors.blocked
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), blockedAuthors.blocked.value.size)

    fun unblockAll() = blockedAuthors.unblockAll()

    /** Invité (application sans compte) : carte « Créer un compte / Se connecter » au lieu du compte. */
    val isGuest: StateFlow<Boolean> = authRepository.isGuest
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** E-mail du compte, relu à chaque changement de session (connexion depuis l'invité). */
    val email: StateFlow<String?> = authRepository.isGuest
        .map { auth.currentUserOrNull()?.email }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), auth.currentUserOrNull()?.email)

    /** Mode IA avancée (fonctions IA lourdes, future offre payante). */
    val heavyAiTask: StateFlow<Boolean> = aiMode.heavyAiTask

    /** Réglage choisi (l'interrupteur), et droit à l'IA avancée (compte connecté, pas un invité). */
    val wantedHeavyAi: StateFlow<Boolean> = aiMode.wantedHeavyAi
    val aiEntitled: StateFlow<Boolean> = aiMode.entitled

    /** Offre payante active et pas encore abonné : la ligne « Faitout Premium » propose l'offre. */
    val canSubscribe: StateFlow<Boolean> = aiMode.canSubscribe

    fun setHeavyAiTask(enabled: Boolean) = aiMode.setHeavyAiTask(enabled)

    /** Pseudo public de la communauté (vide : pas encore choisi). */
    val pseudo: StateFlow<String> = profiles.observeProfile()
        .map { it?.username.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    private val _state = MutableStateFlow(AccountUiState(email = auth.currentUserOrNull()?.email))
    val state: StateFlow<AccountUiState> = _state.asStateFlow()

    /** Administrateur de la communauté (entrée « Administration »), lu en ligne. */
    private val _isAdmin = MutableStateFlow(false)
    val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    init {
        viewModelScope.launch { _isAdmin.value = runCatching { community.me().isAdmin }.getOrDefault(false) }
    }

    fun editPseudo(open: Boolean) {
        if (open && !accountPrompt.requireAccount(R.string.account_required_publish)) return
        _state.update { it.copy(editingPseudo = open, pseudoError = null) }
    }

    fun savePseudo(value: String) {
        if (_state.value.savingPseudo) return
        _state.update { it.copy(savingPseudo = true, pseudoError = null) }
        viewModelScope.launch {
            try {
                community.setPseudo(value)
                _state.update { it.copy(savingPseudo = false, editingPseudo = false) }
            } catch (e: CommunityException) {
                _state.update { it.copy(savingPseudo = false, pseudoError = CommunityMessages.of(e.error)) }
            }
        }
    }

    /** La navigation revient à l'écran de connexion d'elle-même quand la session disparaît. */
    fun signOut() {
        if (_state.value.signingOut) return
        _state.value = _state.value.copy(signingOut = true)
        viewModelScope.launch {
            runCatching { authRepository.signOut() }
            _state.value = _state.value.copy(signingOut = false)
        }
    }
}

@Composable
fun AccountScreen(
    onOpenDevices: () -> Unit,
    onOpenHouseholds: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenLegal: (LegalPage) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPremium: () -> Unit = {},
    viewModel: AccountViewModel = hiltViewModel(),
    dataViewModel: AccountDataViewModel = hiltViewModel(),
    pins: PinnedViewModel = hiltViewModel()
) {
    val afterCooking by pins.afterCooking.collectAsStateWithLifecycle()
    val dataState by dataViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(dataState.deleted) {
        if (dataState.deleted) {
            Toast.makeText(context, R.string.data_deleted, Toast.LENGTH_LONG).show()
            dataViewModel.deletedShown()
        }
    }
    val guest by viewModel.isGuest.collectAsStateWithLifecycle()
    val email by viewModel.email.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pseudo by viewModel.pseudo.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val blockedCount by viewModel.blockedCount.collectAsStateWithLifecycle()
    val householdDiets by viewModel.householdDiets.collectAsStateWithLifecycle()
    val useFridge by viewModel.useFridge.collectAsStateWithLifecycle()
    val priceAdjust by viewModel.priceAdjust.collectAsStateWithLifecycle()
    val aiQuota by viewModel.aiQuota.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        ScreenHeader(
            title = stringResource(R.string.account_title),
            large = true,
            modifier = Modifier.padding(top = 12.dp)
        )
        Column(
            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (guest) GuestCard(onOpenLogin)
            if (!guest) {
                // Carte du profil sur le halo de la marque (refonte 2026-12-13).
                val brand = SmartRecipesTheme.brand
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(brand.glowStart, brand.glowEnd)))
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Column {
                        Text(
                            stringResource(R.string.account_signed_in),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            email ?: stringResource(R.string.account_default_name),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }

            if (!guest) {
                SectionLabel(stringResource(R.string.account_section_sign_in))
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        GoogleLinkRow()
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        PasswordRow()
                    }
                }
            }

            // Communauté coupée : seule l'entrée « Administration » reste (signalements de l'IA).
            if (FeatureFlags.COMMUNITY_IN_APP || isAdmin) {
                SectionLabel(stringResource(R.string.account_section_community))
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        if (FeatureFlags.COMMUNITY_IN_APP) {
                            AccountRow(
                                Icons.Rounded.AlternateEmail,
                                stringResource(R.string.account_pseudo),
                                if (pseudo.isBlank()) stringResource(R.string.account_pseudo_none) else "@$pseudo",
                                onClick = { viewModel.editPseudo(true) }
                            )
                        }
                        if (FeatureFlags.COMMUNITY_IN_APP && blockedCount > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            AccountRow(
                                Icons.Outlined.Block,
                                stringResource(R.string.blocked_authors),
                                pluralStringResource(R.plurals.blocked_authors_detail, blockedCount, blockedCount),
                                onClick = viewModel::unblockAll,
                                showChevron = false
                            )
                        }
                        if (isAdmin) {
                            if (FeatureFlags.COMMUNITY_IN_APP) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            AccountRow(
                                Icons.Outlined.Shield,
                                stringResource(R.string.account_admin),
                                stringResource(R.string.account_admin_detail),
                                onClick = onOpenAdmin
                            )
                        }
                    }
                }
            }

            SectionLabel(stringResource(R.string.account_section_household))
            HouseholdDietsCard(diets = householdDiets, onChange = viewModel::setHouseholdDiets)
            PantryCard(enabled = useFridge, onChange = viewModel::setUseFridge)
            PriceAdjustCard(percent = priceAdjust, onChange = viewModel::setPriceAdjust)

            SectionLabel(stringResource(R.string.account_section_pinned))
            AfterCookingCard(value = afterCooking, onChange = pins::setAfterCooking)

            SectionLabel(stringResource(R.string.account_section_ai))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                // Invité : interrupteur grisé et explication ; l'IA avancée demande un compte.
                val wantedAi by viewModel.wantedHeavyAi.collectAsStateWithLifecycle()
                val entitled by viewModel.aiEntitled.collectAsStateWithLifecycle()
                val canSubscribe by viewModel.canSubscribe.collectAsStateWithLifecycle()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = wantedAi && entitled,
                            enabled = entitled,
                            onValueChange = viewModel::setHeavyAiTask,
                            role = Role.Switch
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.account_ai_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(
                                when {
                                    entitled -> R.string.account_ai_detail
                                    canSubscribe -> R.string.account_ai_premium_offer
                                    else -> R.string.account_ai_account_only
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AiQuotaLine(aiQuota, viewModel.today(), Modifier.padding(top = 4.dp))
                    }
                    Switch(checked = wantedAi && entitled, onCheckedChange = null, enabled = entitled)
                }
            }
            // Offre payante (désactivée tant que FeatureFlags.PREMIUM_BILLING est faux) : comptes seulement.
            if (FeatureFlags.PREMIUM_BILLING && !guest) {
                val canSubscribe by viewModel.canSubscribe.collectAsStateWithLifecycle()
                AccountRow(
                    Icons.Rounded.AutoAwesome,
                    stringResource(R.string.premium_title),
                    stringResource(if (canSubscribe) R.string.account_ai_premium_offer else R.string.premium_active),
                    onClick = onOpenPremium
                )
            }

            SectionLabel(stringResource(R.string.account_section_language))
            LanguageCard()
            // Réaffiche les cartes d'explication masquées par « J'ai compris » (2026-12-14).
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                AccountRow(
                    Icons.Outlined.Lightbulb,
                    stringResource(R.string.hints_reset),
                    stringResource(R.string.hints_reset_detail),
                    onClick = {
                        Hints.reset(context)
                        Toast.makeText(context, R.string.hints_reset_done, Toast.LENGTH_SHORT).show()
                    },
                    showChevron = false
                )
            }

            SectionLabel(stringResource(R.string.account_section_devices))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    AccountRow(
                        Icons.Outlined.Groups,
                        stringResource(R.string.account_households),
                        stringResource(R.string.account_households_detail),
                        onClick = onOpenHouseholds
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AccountRow(
                        Icons.Outlined.Watch,
                        stringResource(R.string.account_devices),
                        stringResource(R.string.account_devices_detail),
                        onClick = onOpenDevices
                    )
                    // Invité : rien à déconnecter (la carte du haut propose de créer un compte).
                    if (!guest) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (!guest) {
                        AccountRow(
                            Icons.AutoMirrored.Rounded.Logout,
                            stringResource(
                                if (state.signingOut) R.string.account_signing_out else R.string.account_sign_out
                            ),
                            stringResource(R.string.account_sign_out_detail),
                            onClick = viewModel::signOut,
                            tint = MaterialTheme.colorScheme.error,
                            showChevron = false
                        )
                    }
                }
            }

            SectionLabel(stringResource(R.string.account_section_data))
            AccountDataCard(
                guest = guest,
                state = dataState,
                onExport = dataViewModel::export,
                onAskDelete = { dataViewModel.askDelete(true) },
                onExportShown = dataViewModel::exportShown
            )

            SectionLabel(stringResource(R.string.account_section_legal))
            LegalCard(onOpenLegal)
            // Prix estimés : mention des sources (Licence Ouverte de l'Insee, ODbL d'Open Prices).
            Text(
                stringResource(R.string.legal_prices_attribution),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                stringResource(R.string.account_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (dataState.confirmingDelete) {
        DeleteDataDialog(
            guest = guest,
            state = dataState,
            onConfirm = dataViewModel::delete,
            onDismiss = { dataViewModel.askDelete(false) }
        )
    }

    if (state.editingPseudo) {
        PseudoDialog(
            initial = pseudo,
            askRules = false,
            saving = state.savingPseudo,
            error = state.pseudoError,
            onConfirm = viewModel::savePseudo,
            onDismiss = { viewModel.editPseudo(false) }
        )
    }
}

@Composable
internal fun AccountRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    showChevron: Boolean = true
) {
    Surface(onClick = onClick, color = Color.Transparent) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icône dans une pastille arrondie teintée (refonte 2026-12-13) ; rouge pour les actions sensibles.
            val neutral = tint == MaterialTheme.colorScheme.onSurface
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (neutral) MaterialTheme.colorScheme.primaryContainer else tint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (neutral) MaterialTheme.colorScheme.onPrimaryContainer else tint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = tint)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (showChevron) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Invité (application sans compte) : ce qu'apporte un compte, et les deux entrées. L'écran de
 * connexion propose de se connecter ou de créer un compte ; les recettes de l'invité suivent.
 */
@Composable
private fun GuestCard(onOpenLogin: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(22.dp), color = colors.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.guest_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onPrimaryContainer
            )
            Text(
                stringResource(R.string.guest_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(
                    stringResource(R.string.guest_create),
                    onClick = onOpenLogin,
                    modifier = Modifier.weight(1f)
                )
                SecondaryButton(
                    stringResource(R.string.login_sign_in),
                    onClick = onOpenLogin,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
