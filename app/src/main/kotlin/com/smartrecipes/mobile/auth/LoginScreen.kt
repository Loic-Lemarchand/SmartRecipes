package com.smartrecipes.mobile.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = "SmartRecipes", style = MaterialTheme.typography.headlineMedium)

        OutlinedTextField(
            value = state.email,
            onValueChange = { viewModel.onEvent(LoginEvent.EmailChanged(it)) },
            label = { Text("E-mail") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LoginTestTags.EMAIL),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = { viewModel.onEvent(LoginEvent.PasswordChanged(it)) },
            label = { Text("Mot de passe") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LoginTestTags.PASSWORD),
        )

        state.errorMessageKey?.let { error ->
            Text(
                text = errorMessage(error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(LoginTestTags.ERROR),
            )
        }

        Button(
            onClick = { viewModel.onEvent(LoginEvent.SubmitSignIn) },
            enabled = state.canSubmit && !state.isSubmitting,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LoginTestTags.SIGN_IN),
        ) { Text("Se connecter") }

        OutlinedButton(
            onClick = { viewModel.onEvent(LoginEvent.SubmitSignUp) },
            enabled = state.canSubmit && !state.isSubmitting,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LoginTestTags.SIGN_UP),
        ) { Text("Créer un compte") }
    }
}

/** Mappe la clé d'erreur vers un message localisé générique (design §8). */
private fun errorMessage(error: LoginError): String = when (error) {
    LoginError.INVALID_CREDENTIALS -> "E-mail ou mot de passe incorrect"
    LoginError.SIGN_UP_INFO -> "Si l'adresse est valide, un e-mail de confirmation a été envoyé"
    LoginError.GENERIC -> "Une erreur est survenue. Réessayez."
}
