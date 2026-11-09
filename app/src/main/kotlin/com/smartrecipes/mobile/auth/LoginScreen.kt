package com.smartrecipes.mobile.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.account.LegalPage
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme

object LoginTestTags {
    const val EMAIL = "login_email"
    const val PASSWORD = "login_password"
    const val SIGN_IN = "login_sign_in"
    const val SIGN_UP = "login_sign_up"
    const val ERROR = "login_error"
}

/** Écran de connexion (e-mail/mot de passe), design §8. Messages génériques, validation locale. */
@Composable
fun LoginScreen(
    modifier: Modifier = Modifier,
    onOpenLegal: (LegalPage) -> Unit = {},
    viewModel: LoginViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val brand = SmartRecipesTheme.brand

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
                .clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))
                .background(MaterialTheme.colorScheme.primary)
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
                "Mijote",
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
            val fieldShape = RoundedCornerShape(14.dp)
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

            state.errorMessageKey?.let { error ->
                Text(
                    text = stringResource(errorMessage(error)),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(LoginTestTags.ERROR)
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
}

/** Mappe la clé d'erreur vers un message localisé générique (design §8). */
private fun errorMessage(error: LoginError): Int = when (error) {
    LoginError.INVALID_CREDENTIALS -> R.string.login_invalid
    LoginError.SIGN_UP_INFO -> R.string.login_sign_up_info
    LoginError.GUEST_DATA_UNSAVED -> R.string.login_guest_data_unsaved
    LoginError.GUEST_MERGE_FAILED -> R.string.login_guest_merge_failed
    LoginError.GENERIC -> R.string.community_error_unknown
}
