package com.smartrecipes.mobile.auth

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests Compose de l'écran de connexion (validation locale, design §8). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class LoginScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun viewModel() = LoginViewModel(mockk(relaxed = true))

    @Test
    fun `le bouton de connexion est desactive tant que les champs sont invalides`() {
        composeRule.setContent { LoginScreen(viewModel = viewModel()) }

        composeRule.onNodeWithTag(LoginTestTags.SIGN_IN).assertIsNotEnabled()

        composeRule.onNodeWithTag(LoginTestTags.EMAIL).performTextInput("alice@example.com")
        composeRule.onNodeWithTag(LoginTestTags.PASSWORD).performTextInput("password1")

        composeRule.onNodeWithTag(LoginTestTags.SIGN_IN).assertIsEnabled()
    }

    @Test
    fun `un e-mail invalide garde le bouton desactive`() {
        composeRule.setContent { LoginScreen(viewModel = viewModel()) }

        composeRule.onNodeWithTag(LoginTestTags.EMAIL).performTextInput("pas-un-email")
        composeRule.onNodeWithTag(LoginTestTags.PASSWORD).performTextInput("password1")

        composeRule.onNodeWithTag(LoginTestTags.SIGN_IN).assertIsNotEnabled()
    }
}
