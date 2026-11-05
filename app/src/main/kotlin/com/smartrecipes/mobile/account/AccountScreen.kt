package com.smartrecipes.mobile.account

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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.community.CommunityMessages
import com.smartrecipes.mobile.community.PseudoDialog
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.repository.AuthRepository
import com.smartrecipes.shared.domain.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.auth.Auth
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountUiState(
    val email: String? = null,
    val signingOut: Boolean = false,
    val editingPseudo: Boolean = false,
    val savingPseudo: Boolean = false,
    val pseudoError: String? = null
)

/** Réglages : compte, pseudo public, mode IA avancée, appareils connectés, déconnexion. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    auth: Auth,
    profiles: ProfileRepository,
    private val authRepository: AuthRepository,
    private val community: CommunityRepository,
    private val aiMode: AiMode
) : ViewModel() {

    /** Mode IA avancée (fonctions IA lourdes, future offre payante). */
    val heavyAiTask: StateFlow<Boolean> = aiMode.heavyAiTask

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

    fun editPseudo(open: Boolean) = _state.update { it.copy(editingPseudo = open, pseudoError = null) }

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
    onOpenAdmin: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AccountViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val heavyAi by viewModel.heavyAiTask.collectAsStateWithLifecycle()
    val pseudo by viewModel.pseudo.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        ScreenHeader(title = "Réglages", large = true, modifier = Modifier.padding(top = 12.dp))
        Column(
            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column {
                    Text(
                        "Connecté",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(state.email ?: "Compte SmartRecipes", style = MaterialTheme.typography.titleSmall)
                }
            }

            SectionLabel("Communauté")
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    AccountRow(
                        Icons.Rounded.AlternateEmail,
                        "Pseudo public",
                        if (pseudo.isBlank()) "Pas encore choisi · demandé à la première publication" else "@$pseudo",
                        onClick = { viewModel.editPseudo(true) }
                    )
                    if (isAdmin) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        AccountRow(
                            Icons.Outlined.Shield,
                            "Administration",
                            "Signalements, recettes masquées, plats",
                            onClick = onOpenAdmin
                        )
                    }
                }
            }

            SectionLabel("Intelligence artificielle")
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = heavyAi, onValueChange = viewModel::setHeavyAiTask, role = Role.Switch)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text("IA avancée", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Illustrations des recettes, assistant en cuisine, nutrition, étiquettes. " +
                                "Bientôt réservée à l’offre payante.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = heavyAi, onCheckedChange = null)
                }
            }

            SectionLabel("Appareils")
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    AccountRow(
                        Icons.Outlined.Watch,
                        "Appareils connectés",
                        "Montres Wear OS liées à ce compte",
                        onClick = onOpenDevices
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AccountRow(
                        Icons.AutoMirrored.Rounded.Logout,
                        if (state.signingOut) "Déconnexion…" else "Se déconnecter",
                        "Déconnecte aussi les montres liées",
                        onClick = viewModel::signOut,
                        tint = MaterialTheme.colorScheme.error,
                        showChevron = false
                    )
                }
            }
        }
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
private fun AccountRow(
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint)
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
