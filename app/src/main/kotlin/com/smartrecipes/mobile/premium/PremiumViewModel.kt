package com.smartrecipes.mobile.premium

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.data.auth.GuestToken
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.auth.Auth
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'écran « Faitout Premium ». */
data class PremiumUiState(
    val loading: Boolean = true,
    val plans: List<PremiumPlans.Plan> = emptyList(),
    val selected: PremiumPlans.Period = PremiumPlans.Period.YEARLY,
    val savingPercent: Int? = null,
    val status: PremiumStatus = PremiumStatus.NONE,
    /** Invité : il faut un compte pour s'abonner (le droit suit le compte). */
    val needsAccount: Boolean = false,
    val message: UiText? = null
)

@HiltViewModel
class PremiumViewModel @Inject constructor(
    private val billing: PlayBilling,
    private val repository: PremiumRepository,
    private val auth: Auth
) : ViewModel() {

    private val _state = MutableStateFlow(PremiumUiState())
    val state: StateFlow<PremiumUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { repository.status.collect { s -> _state.update { it.copy(status = s) } } }
        viewModelScope.launch {
            billing.events.collect { event -> _state.update { it.copy(message = messageOf(event)) } }
        }
        load()
    }

    fun load() {
        val session = auth.currentSessionOrNull()
        if (session == null || GuestToken.isAnonymous(session.accessToken)) {
            _state.update { it.copy(loading = false, needsAccount = true) }
            return
        }
        _state.update { it.copy(loading = true, needsAccount = false) }
        viewModelScope.launch {
            repository.refresh()
            val plans = billing.plans()
            _state.update { current ->
                current.copy(
                    loading = false,
                    plans = plans,
                    savingPercent = PremiumPlans.yearlySavingPercent(plans),
                    // Formule annuelle choisie d'office si elle existe, sinon la seule proposée.
                    selected = plans.firstOrNull { it.period == current.selected }?.period
                        ?: plans.firstOrNull()?.period ?: current.selected
                )
            }
        }
    }

    fun select(period: PremiumPlans.Period) = _state.update { it.copy(selected = period) }

    fun subscribe(activity: Activity) {
        val plan = _state.value.plans.firstOrNull { it.period == _state.value.selected } ?: return
        if (!billing.launch(activity, plan)) {
            _state.update { it.copy(message = UiText.Res(R.string.premium_store_error)) }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun messageOf(event: PurchaseEvent): UiText? = when (event) {
        PurchaseEvent.Granted -> UiText.Res(R.string.premium_granted)
        PurchaseEvent.Pending -> UiText.Res(R.string.premium_pending)
        PurchaseEvent.VerifyLater -> UiText.Res(R.string.premium_verify_later)
        PurchaseEvent.Refused -> UiText.Res(R.string.premium_refused)
        PurchaseEvent.StoreError -> UiText.Res(R.string.premium_store_error)
        PurchaseEvent.Cancelled -> null
    }
}
