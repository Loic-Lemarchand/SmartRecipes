package com.smartrecipes.mobile.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.account.LegalPage
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import kotlinx.coroutines.launch

object LoginTestTags {
    const val EMAIL = "login_email"
    const val PASSWORD = "login_password"
    const val SIGN_IN = "login_sign_in"
    const val SIGN_UP = "login_sign_up"
    const val ERROR = "login_error"
    const val GOOGLE = "login_google"
    const val FORGOT = "login_forgot"
    const val RESET_EMAIL = "login_reset_email"
    const val RESET_SEND = "login_reset_send"
    const val RESET_SENT = "login_reset_sent"
    const val CONFIRM_SENT = "login_confirm_sent"
}

/** Écran de connexion (Google, e-mail/mot de passe), design §8. Messages génériques, validation locale. */
@Composable
fun LoginScreen(
    modifier: Modifier = Modifier,
    onOpenLegal: (LegalPage) -> Unit = {},
    viewModel: LoginViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val brand = SmartRecipesTheme.brand
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val googleClient = remember(viewModel.googleWebClientId) { GoogleSignInClient(viewModel.googleWebClientId) }
    val onGoogle: () -> Unit = {
        viewModel.onEvent(LoginEvent.GoogleStarted)
        scope.launch { viewModel.onEvent(LoginEvent.GoogleResult(googleClient.signIn(context))) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp))
                // Refonte 2026-12-13 : dégradé basilic (plus profond en bas) et deux cercles de lumière.
                .background(
                    Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimaryContainer)
                    )
                )
                .drawBehind {
                    drawCircle(
                        Color.White.copy(alpha = 0.07f),
                        radius = size.width * 0.55f,
                        center = Offset(size.width, 0f)
                    )
                    drawCircle(
                        brand.accent.copy(alpha = 0.16f),
                        radius = size.width * 0.28f,
                        center = Offset(size.width * 0.92f, size.height * 0.88f)
                    )
                }
                .statusBarsPadding()
                .padding(start = 28.dp, end = 28.dp, top = 72.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(brand.accent))
                Box(
                    Modifier.size(
                        44.dp
                    ).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(
                            RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp)
                        )
                        .background(brand.tints.first().background)
                )
            }
            Text(
                "Faitout",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onPrimary
            )
            Text(
                stringResource(R.string.login_tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.googleAvailable) {
                GoogleButton(
                    onClick = onGoogle,
                    enabled = !state.isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(LoginTestTags.GOOGLE)
                )
                Text(
                    stringResource(R.string.login_or),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val fieldShape = RoundedCornerShape(18.dp)
            val fieldColors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            )
            OutlinedTextField(
                value = state.email,
                onValueChange = { viewModel.onEvent(LoginEvent.EmailChanged(it)) },
                label = { Text(stringResource(R.string.login_email)) },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LoginTestTags.EMAIL)
            )
            OutlinedTextField(
                value = state.password,
                onValueChange = { viewModel.onEvent(LoginEvent.PasswordChanged(it)) },
                label = { Text(stringResource(R.string.login_password)) },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LoginTestTags.PASSWORD)
            )
            TextButton(
                onClick = { viewModel.onEvent(LoginEvent.ResetOpened) },
                enabled = !state.isSubmitting,
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag(LoginTestTags.FORGOT)
            ) { Text(stringResource(R.string.login_forgot_password), style = MaterialTheme.typography.labelLarge) }
            if (state.resetSent) {
                Text(
                    stringResource(R.string.login_reset_sent),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(LoginTestTags.RESET_SENT)
                )
            }

            state.errorMessageKey?.let { error ->
                Text(
                    text = stringResource(errorMessage(error)),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(LoginTestTags.ERROR)
                )
            }
            state.confirmationEmail?.let { email ->
                Text(
                    text = stringResource(R.string.login_confirm_email_sent, email),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag(LoginTestTags.CONFIRM_SENT)
                )
            }

            PrimaryButton(
                stringResource(R.string.login_sign_in),
                onClick = { viewModel.onEvent(LoginEvent.SubmitSignIn) },
                enabled = state.canSubmit,
                loading = state.isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LoginTestTags.SIGN_IN)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.login_no_account),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { viewModel.onEvent(LoginEvent.SubmitSignUp) },
                    enabled = state.canSubmit && !state.isSubmitting,
                    modifier = Modifier.testTag(LoginTestTags.SIGN_UP)
                ) { Text(stringResource(R.string.login_create_account), style = MaterialTheme.typography.labelLarge) }
            }

            // Acceptation des conditions à la création du compte (version enregistrée côté serveur).
            Text(
                stringResource(R.string.login_terms_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onOpenLegal(LegalPage.TERMS) }) {
                    Text(stringResource(R.string.legal_terms), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = { onOpenLegal(LegalPage.PRIVACY) }) {
                    Text(stringResource(R.string.legal_privacy), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    state.reset?.let { reset ->
        ResetPasswordDialog(
            initialEmail = state.email,
            reset = reset,
            onSend = { viewModel.onEvent(LoginEvent.SendReset(it)) },
            onDismiss = { viewModel.onEvent(LoginEvent.ResetDismissed) }
        )
    }
}

/** « Mot de passe oublié ? » : adresse (préremplie), envoi du lien vers la page du site (N15). */
@Composable
private fun ResetPasswordDialog(
    initialEmail: String,
    reset: PasswordReset,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    AlertDialog(
        onDismissRequest = { if (!reset.sending) onDismiss() },
        title = { Text(stringResource(R.string.login_reset_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.login_reset_detail), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(stringResource(R.string.login_email)) },
                    singleLine = true,
                    isError = reset.invalidEmail,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(LoginTestTags.RESET_EMAIL)
                )
                val problem = when {
                    reset.invalidEmail -> R.string.login_reset_invalid_email
                    reset.failed -> R.string.login_reset_failed
                    else -> null
                }
                problem?.let {
                    Text(
                        stringResource(it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSend(email) },
                enabled = !reset.sending,
                modifier = Modifier.testTag(LoginTestTags.RESET_SEND)
            ) { Text(stringResource(R.string.login_reset_send)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !reset.sending) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** « Continuer avec Google » : contour, logo G en couleurs (consignes de marque de Google). */
@Composable
private fun GoogleButton(onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(56.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 20.dp)
    ) {
        Image(painterResource(R.drawable.ic_google_g), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.login_with_google), style = MaterialTheme.typography.labelLarge)
    }
}

/** Mappe la clé d'erreur vers un message localisé générique (design §8). */
private fun errorMessage(error: LoginError): Int = when (error) {
    LoginError.INVALID_CREDENTIALS -> R.string.login_invalid
    LoginError.SIGN_UP_INFO -> R.string.login_sign_up_info
    LoginError.GUEST_DATA_UNSAVED -> R.string.login_guest_data_unsaved
    LoginError.GUEST_MERGE_FAILED -> R.string.login_guest_merge_failed
    LoginError.NO_GOOGLE_ACCOUNT -> R.string.login_no_google_account
    LoginError.GOOGLE_FAILED -> R.string.login_google_failed
    LoginError.EMAIL_NOT_CONFIRMED -> R.string.login_email_not_confirmed
    LoginError.ACCOUNT_EXISTS -> R.string.login_account_exists
    LoginError.GOOGLE_ACCOUNT -> R.string.login_google_account
    LoginError.GENERIC -> R.string.community_error_unknown
}
