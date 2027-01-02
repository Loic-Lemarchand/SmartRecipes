package com.smartrecipes.mobile.account

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.auth.GoogleSignInClient
import com.smartrecipes.mobile.auth.GoogleSignInOutcome
import com.smartrecipes.mobile.auth.PasswordDialog
import com.smartrecipes.mobile.auth.SignInMethods
import com.smartrecipes.shared.config.SupabaseConfig
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Échec de la liaison d'un compte Google (messages génériques, design §8). */
enum class GoogleLinkError {
    NO_GOOGLE_ACCOUNT,

    /** Ce compte Google sert déjà à un autre compte Faitout. */
    ALREADY_USED,

    /** Liaison manuelle désactivée dans Supabase (réglage du projet). */
    UNAVAILABLE,
    FAILED;

    companion object {
        /** Code d'erreur d'Auth (`error_code`) → message. */
        fun of(errorCode: String?): GoogleLinkError = when (errorCode) {
            "identity_already_exists", "email_exists" -> ALREADY_USED
            "manual_linking_disabled" -> UNAVAILABLE
            else -> FAILED
        }

        /** `error_code` du corps d'erreur d'Auth (`{"code":422,"error_code":"…","msg":"…"}`). */
        internal fun codeOf(body: String): String? = runCatching {
            Json.parseToJsonElement(body).jsonObject["error_code"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }
}

/**
 * Liaison a posteriori d'un compte Google au compte Faitout connecté (créé par e-mail) : ensuite,
 * « Continuer avec Google » ouvre ce même compte. Jeton Google natif (Credential Manager) envoyé à
 * Auth avec `link_identity` et la session de l'utilisateur (« manual linking » de Supabase, à activer
 * dans le projet : Authentication › Sign In / Providers › « Allow manual linking »).
 */
class GoogleLinker @Inject constructor(private val client: SupabaseClient) {

    /** Adresse du compte Google lié, `""` si lié sans adresse connue, null si aucun. */
    fun linkedGoogleEmail(): String? = client.auth.currentUserOrNull()?.identities
        ?.firstOrNull { it.provider == "google" }
        ?.let { it.identityData["email"]?.jsonPrimitive?.contentOrNull.orEmpty() }

    /** @return null si le compte Google est lié, sinon la raison de l'échec. */
    suspend fun link(idToken: String, rawNonce: String): GoogleLinkError? {
        val session = client.auth.currentSessionOrNull() ?: return GoogleLinkError.FAILED
        return try {
            val response = client.httpClient.request(
                "${client.supabaseHttpUrl}/auth/v1/token?grant_type=id_token"
            ) {
                method = HttpMethod.Post
                header("apikey", client.supabaseKey)
                header(HttpHeaders.Authorization, "Bearer ${session.accessToken}")
                contentType(ContentType.Application.Json)
                setBody(
                    buildJsonObject {
                        put("provider", "google")
                        put("id_token", idToken)
                        put("nonce", rawNonce)
                        put("link_identity", true)
                    }.toString()
                )
            }
            if (!response.status.isSuccess()) {
                val code = GoogleLinkError.codeOf(response.bodyAsText())
                AppLogger.warn("google_link_refused status=${response.status.value} code=$code")
                return GoogleLinkError.of(code)
            }
            // Identités relues : la ligne du compte affiche l'adresse Google liée.
            runCatching { client.auth.retrieveUserForCurrentSession(updateSession = true) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // Réseau coupé, délai dépassé : la liaison peut être relancée.
            AppLogger.warn("google_link_failed", e)
            GoogleLinkError.FAILED
        }
    }
}

/** État de la ligne « Compte Google » des réglages. */
data class GoogleLinkUiState(
    val linkedEmail: String? = null,
    val linking: Boolean = false,
    val error: GoogleLinkError? = null,
    /** Liaison réussie à l'instant : message bref. */
    val justLinked: Boolean = false
)

@HiltViewModel
class GoogleLinkViewModel @Inject constructor(
    private val linker: GoogleLinker,
    config: SupabaseConfig
) : ViewModel() {

    val webClientId: String = config.googleWebClientId

    private val _state = MutableStateFlow(GoogleLinkUiState(linkedEmail = linker.linkedGoogleEmail()))
    val state: StateFlow<GoogleLinkUiState> = _state.asStateFlow()

    fun started() = _state.update { it.copy(linking = true, error = null) }

    fun onOutcome(outcome: GoogleSignInOutcome) {
        when (outcome) {
            // Fenêtre fermée : retour silencieux.
            GoogleSignInOutcome.Cancelled -> _state.update { it.copy(linking = false) }
            GoogleSignInOutcome.NoAccount ->
                _state.update { it.copy(linking = false, error = GoogleLinkError.NO_GOOGLE_ACCOUNT) }
            GoogleSignInOutcome.Failed -> _state.update { it.copy(linking = false, error = GoogleLinkError.FAILED) }
            is GoogleSignInOutcome.Success -> viewModelScope.launch {
                val error = linker.link(outcome.idToken, outcome.rawNonce)
                _state.update {
                    it.copy(
                        linking = false,
                        error = error,
                        justLinked = error == null,
                        linkedEmail = if (error == null) linker.linkedGoogleEmail() ?: "" else it.linkedEmail
                    )
                }
            }
        }
    }

    fun linkedShown() = _state.update { it.copy(justLinked = false) }
}

object GoogleLinkTestTags {
    const val ROW = "account_google_link"
    const val ERROR = "account_google_link_error"
}

/**
 * Ligne « Compte Google » (compte connecté, pas un invité) : lier un compte Google, ou l'adresse
 * Google déjà liée. Absente si l'identifiant OAuth Web manque dans la configuration.
 */
@Composable
fun GoogleLinkRow(viewModel: GoogleLinkViewModel = hiltViewModel()) {
    if (viewModel.webClientId.isBlank()) return
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val google = remember(viewModel.webClientId) { GoogleSignInClient(viewModel.webClientId) }
    LaunchedEffect(state.justLinked) {
        if (state.justLinked) {
            Toast.makeText(context, R.string.account_google_linked_toast, Toast.LENGTH_LONG).show()
            viewModel.linkedShown()
        }
    }
    val linked = state.linkedEmail
    Column(Modifier.testTag(GoogleLinkTestTags.ROW)) {
        AccountRow(
            Icons.Outlined.Link,
            stringResource(
                when {
                    linked != null -> R.string.account_google_linked
                    state.linking -> R.string.account_google_linking
                    else -> R.string.account_google_link
                }
            ),
            when {
                linked.isNullOrBlank() && linked != null -> stringResource(R.string.account_google_linked_detail)
                linked != null -> linked
                else -> stringResource(R.string.account_google_link_detail)
            },
            onClick = {
                if (linked != null || state.linking) return@AccountRow
                viewModel.started()
                scope.launch { viewModel.onOutcome(google.signIn(context)) }
            },
            showChevron = linked == null
        )
        state.error?.let { error ->
            Text(
                stringResource(
                    when (error) {
                        GoogleLinkError.NO_GOOGLE_ACCOUNT -> R.string.login_no_google_account
                        GoogleLinkError.ALREADY_USED -> R.string.account_google_link_already_used
                        GoogleLinkError.UNAVAILABLE -> R.string.account_google_link_unavailable
                        GoogleLinkError.FAILED -> R.string.account_google_link_failed
                    }
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(start = 54.dp, end = 16.dp, bottom = 12.dp)
                    .testTag(GoogleLinkTestTags.ERROR)
            )
        }
    }
}

/** Ligne « Mot de passe » : l'ajouter (compte créé avec Google) ou le changer. */
@HiltViewModel
class PasswordSettingViewModel @Inject constructor(val methods: SignInMethods) : ViewModel() {
    private val _hasPassword = MutableStateFlow(methods.hasPassword())
    val hasPassword: StateFlow<Boolean> = _hasPassword.asStateFlow()

    fun saved() {
        _hasPassword.value = true
    }
}

object PasswordRowTestTags {
    const val ROW = "account_password_row"
}

@Composable
fun PasswordRow(viewModel: PasswordSettingViewModel = hiltViewModel()) {
    val hasPassword by viewModel.hasPassword.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    Column(Modifier.testTag(PasswordRowTestTags.ROW)) {
        AccountRow(
            Icons.Outlined.Key,
            stringResource(if (hasPassword) R.string.account_password_change else R.string.account_password_add),
            stringResource(
                if (hasPassword) R.string.account_password_change_detail else R.string.account_password_add_detail
            ),
            onClick = { open = true }
        )
    }
    if (open) {
        PasswordDialog(
            methods = viewModel.methods,
            title = if (hasPassword) R.string.account_password_change else R.string.account_password_add,
            detail = if (hasPassword) R.string.password_change_detail else R.string.password_add_detail,
            dismissLabel = R.string.cancel,
            onDone = { open = false },
            onSaved = {
                open = false
                viewModel.saved()
                Toast.makeText(context, R.string.password_saved, Toast.LENGTH_LONG).show()
            }
        )
    }
}
