package com.smartrecipes.mobile.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.auth.AccountPrompt
import com.smartrecipes.mobile.auth.SignInMethods
import com.smartrecipes.shared.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** Expose l'état de session pour piloter la navigation (design §8) ; null tant qu'il est inconnu. */
@HiltViewModel
class SessionViewModel @Inject constructor(
    authRepository: AuthRepository,
    /** Demande de compte (fonctions réservées aux comptes), affichée à la racine de la navigation. */
    val accountPrompt: AccountPrompt,
    /** Moyens de connexion d'un même compte : messages après une connexion Google (racine de la navigation). */
    val signInMethods: SignInMethods
) : ViewModel() {

    val isSignedIn: StateFlow<Boolean?> = authRepository.isSignedIn.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null
    )

    /** Invité (sans compte) ; null tant que la session est inconnue. */
    val isGuest: StateFlow<Boolean?> = authRepository.isGuest.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null
    )
}
