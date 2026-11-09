package com.smartrecipes.mobile.auth

import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fonctions réservées aux comptes (application utilisable sans compte, 2026-11-07) : publier,
 * noter, vérifier, signaler, la montre. Un ViewModel appelle [requireAccount] avant l'action ; pour
 * un invité, la demande est affichée par [AccountPromptDialog] (racine de la navigation), qui mène
 * à l'écran de connexion. Une seule demande à la fois.
 */
@Singleton
class AccountPrompt @Inject constructor(private val currentUser: CurrentUserProvider) {

    private val _reason = MutableStateFlow<Int?>(null)

    /** Raison affichée (ressource), ou null sans demande en cours. */
    val reason: StateFlow<Int?> = _reason.asStateFlow()

    /** Vrai si un compte est connecté ; sinon affiche la demande de compte et renvoie faux. */
    fun requireAccount(@StringRes reason: Int): Boolean {
        if (!currentUser.isGuest()) return true
        _reason.value = reason
        return false
    }

    fun dismiss() {
        _reason.value = null
    }
}

/** Demande de compte, par-dessus l'écran courant ; « Se connecter » ouvre l'écran de connexion. */
@Composable
fun AccountPromptDialog(prompt: AccountPrompt, onSignIn: () -> Unit) {
    val reason by prompt.reason.collectAsStateWithLifecycle()
    val id = reason ?: return
    AlertDialog(
        onDismissRequest = prompt::dismiss,
        title = { Text(stringResource(R.string.account_required_title)) },
        text = { Text(stringResource(id)) },
        confirmButton = {
            TextButton(onClick = {
                prompt.dismiss()
                onSignIn()
            }) { Text(stringResource(R.string.account_required_sign_in)) }
        },
        dismissButton = { TextButton(onClick = prompt::dismiss) { Text(stringResource(R.string.later)) } }
    )
}
