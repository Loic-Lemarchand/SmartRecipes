package com.smartrecipes.wear.auth

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.material3.CircularProgressIndicator
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import com.smartrecipes.wear.R
import com.smartrecipes.wear.ui.RowButton
import com.smartrecipes.wear.ui.WatchList
import com.smartrecipes.wear.ui.header
import com.smartrecipes.wear.ui.note
import kotlinx.coroutines.delay

/** Contenu propre à chaque état non connecté (design §9.2, tableau des messages). */
private data class WaitingContent(
    @androidx.annotation.StringRes val message: Int?,
    val showProgress: Boolean = false,
    val canRetry: Boolean = false,
    val showPlayStore: Boolean = false,
    val retryAfterS: Int? = null
)

private fun contentFor(state: WatchAuthState): WaitingContent = when (state) {
    is WatchAuthState.Checking, is WatchAuthState.Requesting, is WatchAuthState.Redeeming,
    is WatchAuthState.SignedOut, is WatchAuthState.SignedIn
    -> WaitingContent(message = null, showProgress = true)
    is WatchAuthState.WaitingPhone -> WaitingContent(R.string.watch_auth_connecting, showProgress = true)
    is WatchAuthState.PhoneAbsent -> WaitingContent(R.string.watch_auth_phone_absent, canRetry = true)
    is WatchAuthState.AppNotInstalled -> WaitingContent(R.string.watch_auth_install, showPlayStore = true)
    is WatchAuthState.NotSignedInOnPhone -> WaitingContent(R.string.watch_auth_sign_in_phone)
    is WatchAuthState.TimedOut -> WaitingContent(R.string.watch_auth_timeout, canRetry = true)
    is WatchAuthState.PhoneError -> WaitingContent(
        R.string.watch_auth_phone_error,
        canRetry = true,
        retryAfterS = state.retryAfterS
    )
    is WatchAuthState.RetryExhausted -> WaitingContent(R.string.watch_auth_failed, canRetry = true)
    is WatchAuthState.WatchOffline -> WaitingContent(R.string.watch_auth_offline, canRetry = true)
}

/**
 * Écran d'attente unique, SANS champ de saisie (design §9.2, Ex. 7.2) : texte principal, message
 * propre à l'état, « Ouvrir sur le téléphone », et selon l'état « Réessayer » (désactivé pendant
 * `retry_after_s`) ou « Ouvrir le Play Store sur le téléphone ».
 */
@Composable
fun WatchAuthScreen(
    state: WatchAuthState,
    onOpenOnPhone: () -> Unit,
    onOpenPlayStore: () -> Unit,
    onRetry: () -> Unit
) {
    val content = contentFor(state)
    var secondsLeft by remember(state) { mutableIntStateOf(content.retryAfterS ?: 0) }
    LaunchedEffect(state) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft--
        }
    }

    WatchList {
        header(UiText.of(R.string.watch_auth_main), key = "title")
        if (content.showProgress) item(key = "progress") { CircularProgressIndicator() }
        content.message?.let { note(UiText.of(it)) }
        if (content.canRetry) {
            item(key = "retry") {
                RowButton(
                    label = if (secondsLeft > 0) {
                        stringResource(R.string.watch_retry_in, secondsLeft)
                    } else {
                        stringResource(R.string.watch_retry)
                    },
                    onClick = onRetry,
                    icon = Icons.Rounded.Refresh,
                    primary = true,
                    enabled = secondsLeft == 0
                )
            }
        }
        if (content.showPlayStore) {
            item(key = "store") {
                RowButton(
                    label = stringResource(R.string.watch_auth_open_play_store),
                    onClick = onOpenPlayStore,
                    icon = Icons.Rounded.Download,
                    primary = true
                )
            }
        }
        item(key = "phone") {
            RowButton(
                label = stringResource(R.string.watch_auth_open_phone),
                onClick = onOpenOnPhone,
                icon = Icons.Rounded.PhoneAndroid,
                primary = !content.canRetry && !content.showPlayStore
            )
        }
    }
}
