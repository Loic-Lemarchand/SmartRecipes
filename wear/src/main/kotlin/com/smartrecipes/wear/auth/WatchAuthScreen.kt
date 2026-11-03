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
import kotlinx.coroutines.delay

/** Texte principal commun à tous les écrans d'attente (design §9.2, Ex. 7.3). */
private const val MAIN_TEXT = "Ouvrez SmartRecipes sur votre téléphone"

/** Contenu propre à chaque état non connecté (design §9.2, tableau des messages). */
private data class WaitingContent(
    val message: String?,
    val showProgress: Boolean = false,
    val canRetry: Boolean = false,
    val showPlayStore: Boolean = false,
    val retryAfterS: Int? = null,
)

private fun contentFor(state: WatchAuthState): WaitingContent = when (state) {
    is WatchAuthState.Checking, is WatchAuthState.Requesting, is WatchAuthState.Redeeming,
    is WatchAuthState.SignedOut, is WatchAuthState.SignedIn,
    -> WaitingContent(message = null, showProgress = true)
    is WatchAuthState.WaitingPhone -> WaitingContent("Connexion en cours…", showProgress = true)
    is WatchAuthState.PhoneAbsent ->
        WaitingContent("Téléphone introuvable. Rapprochez-le et activez le Bluetooth.", canRetry = true)
    is WatchAuthState.AppNotInstalled ->
        WaitingContent("Installez SmartRecipes sur votre téléphone.", showPlayStore = true)
    is WatchAuthState.NotSignedInOnPhone -> WaitingContent("Connectez-vous d'abord sur votre téléphone")
    is WatchAuthState.TimedOut -> WaitingContent("Le téléphone ne répond pas.", canRetry = true)
    is WatchAuthState.PhoneError -> WaitingContent(
        "Le téléphone n'a pas pu se connecter. Réessayez dans un instant.",
        canRetry = true,
        retryAfterS = state.retryAfterS,
    )
    is WatchAuthState.RetryExhausted -> WaitingContent("La connexion a échoué.", canRetry = true)
    is WatchAuthState.WatchOffline -> WaitingContent("La montre n'a pas de connexion Internet.", canRetry = true)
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
    onRetry: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Text(
                    text = MAIN_TEXT,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { heading() },
                )
            }
            if (content.showProgress) item { CircularProgressIndicator() }
            content.message?.let { message ->
                item {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item {
                Button(onClick = onOpenOnPhone, modifier = Modifier.fillMaxWidth()) {
                    Text("Ouvrir sur le téléphone")
                }
            }
            if (content.showPlayStore) {
                item {
                    Button(onClick = onOpenPlayStore, modifier = Modifier.fillMaxWidth()) {
                        Text("Ouvrir le Play Store sur le téléphone")
                    }
                }
            }
            if (content.canRetry) {
                item {
                    Button(onClick = onRetry, enabled = secondsLeft == 0, modifier = Modifier.fillMaxWidth()) {
                        Text(if (secondsLeft > 0) "Réessayer (${secondsLeft} s)" else "Réessayer")
                    }
                }
            }
        }
    }
}
