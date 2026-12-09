package com.smartrecipes.mobile.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.postgrest.postgrest
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Message affiché à la racine de la navigation après une connexion Google. */
enum class SignInNotice {
    /** Compte e-mail existant relié d'office par Supabase au compte Google de même adresse. */
    GOOGLE_LINKED,

    /** Compte sans mot de passe (créé avec Google) après un essai par e-mail : en ajouter un. */
    OFFER_PASSWORD
}

/** Échec de l'enregistrement d'un mot de passe. */
enum class PasswordError { TOO_SHORT, TOO_LONG, MISMATCH, WEAK, REAUTH, FAILED }

/**
 * Moyens de connexion d'un même compte (une adresse = un compte) : mot de passe, Google, ou les deux.
 *
 * - Compte créé par e-mail puis « Continuer avec Google » avec la même adresse : Supabase relie les deux
 *   identités d'office ; l'application le dit ([SignInNotice.GOOGLE_LINKED]).
 * - Compte créé avec Google puis un essai par e-mail (mot de passe refusé, ou « Créer un compte » sur une
 *   adresse déjà inscrite) : l'écran de connexion renvoie vers Google, puis l'application propose d'ajouter
 *   un mot de passe ([SignInNotice.OFFER_PASSWORD]) pour garder les deux moyens.
 * - Compte › Connexion : lier un compte Google (adresse différente, [com.smartrecipes.mobile.account.GoogleLinker])
 *   et ajouter ou changer le mot de passe.
 */
@Singleton
class SignInMethods @Inject constructor(private val client: SupabaseClient) {

    private val auth: Auth get() = client.auth

    /**
     * Compte créé avec Google, sans mot de passe, pour cette adresse (`sign_in_hint`, N24) ? Auth refuse le
     * mot de passe de la même façon qu'il soit faux ou absent : seul le serveur peut le dire. Faux en cas
     * d'échec (message générique).
     */
    suspend fun isGoogleOnlyAccount(email: String): Boolean = try {
        val data = client.postgrest.rpc("sign_in_hint", buildJsonObject { put("p_email", email.trim()) }).data
        data.trim().removeSurrounding("\"") == "google"
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        AppLogger.warn("sign_in_hint_failed type=${e::class.simpleName}")
        false
    }

    private val _notice = MutableStateFlow<SignInNotice?>(null)
    val notice: StateFlow<SignInNotice?> = _notice.asStateFlow()

    /** Un essai par e-mail a échoué ou buté sur une adresse déjà inscrite : proposer un mot de passe après Google. */
    @Volatile
    var passwordWantedAfterGoogle: Boolean = false

    /** Le compte connecté peut se connecter par mot de passe. */
    fun hasPassword(): Boolean = auth.currentUserOrNull()?.let(::hasPassword) == true

    /** Appelé après une connexion Google réussie. */
    fun afterGoogleSignIn(now: Instant = Instant.now()) {
        val user = auth.currentUserOrNull() ?: return
        val wanted = passwordWantedAfterGoogle
        passwordWantedAfterGoogle = false
        _notice.value = noticeAfterGoogle(user, wanted, now)
    }

    fun dismiss() {
        _notice.value = null
    }

    /**
     * Ajoute ou change le mot de passe du compte connecté. `has_password` (métadonnées de l'utilisateur)
     * le retient : un compte créé avec Google n'a pas d'identité « email » même avec un mot de passe.
     */
    suspend fun setPassword(password: String, confirm: String): PasswordError? {
        problemOf(password, confirm)?.let { return it }
        return try {
            auth.updateUser {
                this.password = password
                data = buildJsonObject { put(HAS_PASSWORD, true) }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthRestException) {
            AppLogger.warn("password_update_refused code=${e.error}")
            when (e.error) {
                "weak_password" -> PasswordError.WEAK
                "reauthentication_needed", "reauthentication_not_valid" -> PasswordError.REAUTH
                else -> PasswordError.FAILED
            }
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // Réseau coupé : rien n'a changé, l'utilisateur peut réessayer.
            AppLogger.warn("password_update_failed", e)
            PasswordError.FAILED
        }
    }

    companion object {
        internal const val HAS_PASSWORD = "has_password"

        /** Identité Google créée il y a moins de ce délai : liaison faite à cette connexion. */
        private val JUST_LINKED = Duration.ofMinutes(10)

        fun hasPassword(user: UserInfo): Boolean = user.identities.orEmpty().any { it.provider == "email" } ||
            user.userMetadata?.get(HAS_PASSWORD)?.jsonPrimitive?.booleanOrNull == true

        fun problemOf(password: String, confirm: String): PasswordError? = when {
            password.length < CredentialValidator.MIN_PASSWORD -> PasswordError.TOO_SHORT
            password.length > CredentialValidator.MAX_PASSWORD -> PasswordError.TOO_LONG
            password != confirm -> PasswordError.MISMATCH
            else -> null
        }

        internal fun noticeAfterGoogle(user: UserInfo, passwordWanted: Boolean, now: Instant): SignInNotice? {
            val identities = user.identities.orEmpty()
            val google = identities.firstOrNull { it.provider == "google" } ?: return null
            val justLinked = runCatching { Instant.parse(google.createdAt) }.getOrNull()
                ?.let { Duration.between(it, now) < JUST_LINKED } == true
            return when {
                // Compte e-mail existant + compte Google de même adresse, reliés à l'instant.
                justLinked && identities.any { it.provider == "email" } -> SignInNotice.GOOGLE_LINKED
                passwordWanted && !hasPassword(user) -> SignInNotice.OFFER_PASSWORD
                else -> null
            }
        }
    }
}

/** Messages de [SignInMethods] à la racine de la navigation (après la connexion Google). */
@Composable
fun SignInMethodsDialogs(methods: SignInMethods) {
    val notice by methods.notice.collectAsStateWithLifecycle()
    when (notice) {
        SignInNotice.GOOGLE_LINKED -> AlertDialog(
            onDismissRequest = methods::dismiss,
            title = { Text(stringResource(R.string.sign_in_google_linked_title)) },
            text = { Text(stringResource(R.string.sign_in_google_linked_text)) },
            confirmButton = { TextButton(onClick = methods::dismiss) { Text(stringResource(R.string.sign_in_ok)) } }
        )
        SignInNotice.OFFER_PASSWORD -> PasswordDialog(
            methods = methods,
            title = R.string.sign_in_offer_password_title,
            detail = R.string.sign_in_offer_password_text,
            dismissLabel = R.string.sign_in_later,
            onDone = methods::dismiss
        )
        null -> Unit
    }
}

object PasswordDialogTestTags {
    const val PASSWORD = "password_dialog_password"
    const val CONFIRM = "password_dialog_confirm"
    const val SAVE = "password_dialog_save"
}

/** Ajouter ou changer le mot de passe du compte connecté (deux saisies identiques). */
@Composable
fun PasswordDialog(
    methods: SignInMethods,
    title: Int,
    detail: Int,
    dismissLabel: Int,
    onDone: () -> Unit,
    onSaved: () -> Unit = onDone
) {
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<PasswordError?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) onDone() },
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium)
                PasswordField(password, { password = it }, R.string.password_new, PasswordDialogTestTags.PASSWORD)
                PasswordField(confirm, { confirm = it }, R.string.password_confirm, PasswordDialogTestTags.CONFIRM)
                error?.let {
                    Text(
                        stringResource(passwordErrorMessage(it)),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                modifier = Modifier.testTag(PasswordDialogTestTags.SAVE),
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        error = methods.setPassword(password, confirm)
                        saving = false
                        if (error == null) onSaved()
                    }
                }
            ) { Text(stringResource(if (saving) R.string.password_saving else R.string.password_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDone, enabled = !saving) { Text(stringResource(dismissLabel)) }
        }
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: Int, tag: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    )
}

internal fun passwordErrorMessage(error: PasswordError): Int = when (error) {
    PasswordError.TOO_SHORT -> R.string.password_too_short
    PasswordError.TOO_LONG -> R.string.password_too_long
    PasswordError.MISMATCH -> R.string.password_mismatch
    PasswordError.WEAK -> R.string.password_weak
    PasswordError.REAUTH -> R.string.password_reauth
    PasswordError.FAILED -> R.string.password_failed
}

/** Réponse de Supabase à « Créer un compte » (confirmation de l'adresse obligatoire). */
enum class SignUpOutcome {
    /** E-mail de confirmation envoyé : l'appareil reste invité jusqu'au clic sur le lien. */
    CONFIRMATION_SENT,

    /** Adresse déjà inscrite (mot de passe ou Google) : rien n'est envoyé. */
    ALREADY_REGISTERED,

    /** Adresse déjà inscrite par un compte créé avec Google, sans mot de passe. */
    REGISTERED_WITH_GOOGLE,

    /** Confirmation désactivée : session ouverte tout de suite. */
    SIGNED_IN;

    companion object {
        /** Utilisateur renvoyé par `signUpWith` ; sans identité, l'adresse était déjà inscrite. */
        fun of(user: UserInfo?): SignUpOutcome = when {
            user == null -> SIGNED_IN
            user.identities?.isEmpty() == true -> ALREADY_REGISTERED
            else -> CONFIRMATION_SENT
        }
    }
}

/** Connexion par e-mail refusée : l'adresse appartient à un compte créé avec Google, sans mot de passe. */
class GoogleOnlyAccountException : IllegalStateException("google_only_account")
