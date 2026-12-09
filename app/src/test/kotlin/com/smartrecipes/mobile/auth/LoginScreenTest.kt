package com.smartrecipes.mobile.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.smartrecipes.shared.config.SupabaseConfig
import io.mockk.mockk
import org.junit.Assert.assertTrue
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

    private fun viewModel() = LoginViewModel(mockk(relaxed = true), config())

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

    @Test
    fun `le bouton Google est propose quand l identifiant Web est configure`() {
        composeRule.setContent { LoginScreen(viewModel = viewModel()) }
        composeRule.onNodeWithTag(LoginTestTags.GOOGLE).assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun `sans identifiant Web, pas de bouton Google`() {
        composeRule.setContent { LoginScreen(viewModel = LoginViewModel(mockk(relaxed = true), config(""))) }
        composeRule.onNodeWithTag(LoginTestTags.GOOGLE).assertDoesNotExist()
    }

    @Test
    fun `mot de passe oublie ouvre la fenetre avec l adresse saisie`() {
        val vm = viewModel()
        composeRule.setContent { LoginScreen(viewModel = vm) }
        composeRule.onNodeWithTag(LoginTestTags.EMAIL).performTextInput("alice@example.com")
        composeRule.onNodeWithTag(LoginTestTags.FORGOT).performScrollTo().performClick()
        assertTrue(vm.state.value.reset != null)
        composeRule.onNodeWithTag(LoginTestTags.RESET_EMAIL, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag(LoginTestTags.RESET_SEND, useUnmergedTree = true).assertIsEnabled()
    }
}

private fun config(webClientId: String = "web-client.apps.googleusercontent.com") =
    SupabaseConfig("https://example.supabase.co", "anon", webClientId)
