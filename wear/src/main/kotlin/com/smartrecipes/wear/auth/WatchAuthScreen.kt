package com.smartrecipes.wear.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import com.smartrecipes.wear.R
import kotlinx.coroutines.delay

/** Texte principal commun à tous les écrans d'attente (design §9.2, Ex. 7.3). */
// Texte principal : R.string.watch_auth_main.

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

    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.watch_auth_main),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { heading() }
                )
            }
            if (content.showProgress) item { CircularProgressIndicator() }
            content.message?.let { message ->
                item {
                    Text(
                        text = stringResource(message),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item {
                Button(onClick = onOpenOnPhone, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.watch_auth_open_phone))
                }
            }
            if (content.showPlayStore) {
                item {
                    Button(onClick = onOpenPlayStore, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.watch_auth_open_play_store))
                    }
                }
            }
            if (content.canRetry) {
                item {
                    Button(onClick = onRetry, enabled = secondsLeft == 0, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (secondsLeft > 0) {
                                stringResource(R.string.watch_retry_in, secondsLeft)
                            } else {
                                stringResource(R.string.watch_retry)
                            }
                        )
                    }
                }
            }
        }
    }
}
