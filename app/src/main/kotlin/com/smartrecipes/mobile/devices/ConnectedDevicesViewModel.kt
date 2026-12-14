package com.smartrecipes.mobile.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.shared.data.remote.DeviceSessionsDataSource
import com.smartrecipes.shared.data.remote.dto.DeviceSessionDto
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Ligne affichée : nom de la montre et « vue le … » (design §9.5). */
data class DeviceRow(val id: String, val name: String, val lastSeen: String?)

data class ConnectedDevicesUiState(
    val isLoading: Boolean = true,
    val devices: List<DeviceRow> = emptyList(),
    /** Message ponctuel (snackbar) ; consommé par [ConnectedDevicesViewModel.messageShown]. */
    val message: UiText? = null,
    val disconnectingId: String? = null
)

/**
 * « Appareils connectés » (design §9.5) : sessions de montre actives, triées par `last_seen_at`
 * décroissant ; « Déconnecter » → `revoke_device_session` (+ `/auth/logout`). Erreur RPC →
 * snackbar et ligne inchangée.
 */
@HiltViewModel
class ConnectedDevicesViewModel @Inject constructor(
    private val deviceSessions: DeviceSessionsDataSource,
    private val coordinator: WatchAuthCoordinator
) : ViewModel() {

    private val _state = MutableStateFlow(ConnectedDevicesUiState())
    val state: StateFlow<ConnectedDevicesUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    @Suppress("TooGenericExceptionCaught")
    fun refresh() {
        _state.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            try {
                val rows = deviceSessions.listActive().map(::toRow)
                _state.update { it.copy(isLoading = false, devices = rows) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.warn("device_list_failed", e)
                _state.update { it.copy(isLoading = false, message = MSG_LOAD_FAILED) }
            }
        }
    }

    fun disconnect(id: String) {
        val current = _state.value
        if (current.disconnectingId != null) return
        _state.update { it.copy(disconnectingId = id) }
        viewModelScope.launch {
            val others = current.devices.count { it.id != id }
            val ok = coordinator.disconnectWatch(UUID.fromString(id), otherActiveCount = others)
            _state.update { s ->
                if (ok) {
                    s.copy(disconnectingId = null, devices = s.devices.filterNot { it.id == id })
                } else {
                    s.copy(disconnectingId = null, message = MSG_REVOKE_FAILED)
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun toRow(dto: DeviceSessionDto) = DeviceRow(
        id = dto.id,
        name = dto.deviceName,
        lastSeen = dto.lastSeenAt?.let(::formatLastSeen)
    )

    private fun formatLastSeen(iso: String): String? = runCatching {
        OffsetDateTime.parse(iso)
            .atZoneSameInstant(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
    }.getOrNull()

    companion object {
        val MSG_LOAD_FAILED = UiText.of(R.string.devices_load_failed)
        val MSG_REVOKE_FAILED = UiText.of(R.string.devices_revoke_failed)
    }
}
