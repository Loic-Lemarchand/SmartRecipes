package com.smartrecipes.mobile.auth

import com.smartrecipes.shared.config.SupabaseConfig
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LoginViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `canSubmit refletant la validation locale`() {
        val vm = LoginViewModel(mockk(relaxed = true), config())
        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        assertTrue(vm.state.value.canSubmit)

        vm.onEvent(LoginEvent.EmailChanged("invalide"))
        assertFalse(vm.state.value.canSubmit)
    }

    @Test
    fun `soumission invalide affiche INVALID_CREDENTIALS sans appeler le reseau`() {
        val vm = LoginViewModel(mockk(relaxed = true), config())
        vm.onEvent(LoginEvent.EmailChanged("x"))
        vm.onEvent(LoginEvent.PasswordChanged("short"))
        vm.onEvent(LoginEvent.SubmitSignIn)
        assertEquals(LoginError.INVALID_CREDENTIALS, vm.state.value.errorMessageKey)
    }

    @Test
    fun `echec d'authentification donne un message generique`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signInWithEmail(any(), any()) } throws RuntimeException("invalid_credentials")
        val vm = LoginViewModel(repo, config())

        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        vm.onEvent(LoginEvent.SubmitSignIn)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(LoginError.INVALID_CREDENTIALS, vm.state.value.errorMessageKey)
        assertFalse(vm.state.value.isSubmitting)
    }

    @Test
    fun `succes efface l'erreur`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signInWithEmail(any(), any()) } returns Unit
        val vm = LoginViewModel(repo, config())

        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        vm.onEvent(LoginEvent.SubmitSignIn)
        dispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.state.value.errorMessageKey)
        assertFalse(vm.state.value.isSubmitting)
    }

    @Test
    fun `Google annule revient a l ecran sans message`() {
        val vm = LoginViewModel(mockk(relaxed = true), config())
        vm.onEvent(LoginEvent.GoogleStarted)
        assertTrue(vm.state.value.isSubmitting)
        vm.onEvent(LoginEvent.GoogleResult(GoogleSignInOutcome.Cancelled))
        assertFalse(vm.state.value.isSubmitting)
        assertNull(vm.state.value.errorMessageKey)
    }

    @Test
    fun `aucun compte Google donne un message dedie`() {
        val vm = LoginViewModel(mockk(relaxed = true), config())
        vm.onEvent(LoginEvent.GoogleResult(GoogleSignInOutcome.NoAccount))
        assertEquals(LoginError.NO_GOOGLE_ACCOUNT, vm.state.value.errorMessageKey)
    }

    @Test
    fun `jeton Google transmis a Supabase avec le nonce brut`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signInWithGoogle("jeton", "brut") } returns Unit
        val vm = LoginViewModel(repo, config())

        vm.onEvent(LoginEvent.GoogleResult(GoogleSignInOutcome.Success("jeton", "brut")))
        dispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { repo.signInWithGoogle("jeton", "brut") }
        assertNull(vm.state.value.errorMessageKey)
        assertFalse(vm.state.value.isSubmitting)
    }

    @Test
    fun `refus de Supabase donne un message generique Google`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signInWithGoogle(any(), any()) } throws RuntimeException("invalid nonce")
        val vm = LoginViewModel(repo, config())

        vm.onEvent(LoginEvent.GoogleResult(GoogleSignInOutcome.Success("jeton", "brut")))
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(LoginError.GOOGLE_FAILED, vm.state.value.errorMessageKey)
    }

    @Test
    fun `sans identifiant Web le bouton Google est masque`() {
        assertFalse(LoginViewModel(mockk(relaxed = true), config("")).state.value.googleAvailable)
        assertTrue(LoginViewModel(mockk(relaxed = true), config()).state.value.googleAvailable)
    }

    @Test
    fun `mot de passe oublie - adresse invalide refusee sans appel`() {
        val repo = mockk<AuthRepositoryImpl>(relaxed = true)
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.ResetOpened)
        vm.onEvent(LoginEvent.SendReset("pas-un-email"))
        assertTrue(vm.state.value.reset?.invalidEmail == true)
        coVerify(exactly = 0) { repo.resetPassword(any()) }
    }

    @Test
    fun `mot de passe oublie - envoi puis message, fenetre fermee`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.resetPassword("alice@example.com") } returns Unit
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.ResetOpened)
        vm.onEvent(LoginEvent.SendReset("alice@example.com"))
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.state.value.reset)
        assertTrue(vm.state.value.resetSent)
    }

    @Test
    fun `mot de passe oublie - echec garde la fenetre ouverte`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.resetPassword(any()) } throws RuntimeException("over_email_send_rate_limit")
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.ResetOpened)
        vm.onEvent(LoginEvent.SendReset("alice@example.com"))
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.state.value.reset?.failed == true)
        assertFalse(vm.state.value.resetSent)
    }

    @Test
    fun `creation de compte - adresse a confirmer annoncee`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signUpWithEmail("alice@example.com", "motdepasse1") } returns SignUpOutcome.CONFIRMATION_SENT
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.EmailChanged(" alice@example.com "))
        vm.onEvent(LoginEvent.PasswordChanged("motdepasse1"))
        vm.onEvent(LoginEvent.SubmitSignUp)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("alice@example.com", vm.state.value.confirmationEmail)
        assertNull(vm.state.value.errorMessageKey)
    }

    @Test
    fun `creation de compte - adresse deja inscrite renvoie vers la connexion`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signUpWithEmail(any(), any()) } returns SignUpOutcome.ALREADY_REGISTERED
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("motdepasse1"))
        vm.onEvent(LoginEvent.SubmitSignUp)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginError.ACCOUNT_EXISTS, vm.state.value.errorMessageKey)
        assertNull(vm.state.value.confirmationEmail)
    }

    @Test
    fun `connexion par e-mail sur un compte Google - message clair`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signInWithEmail(any(), any()) } throws GoogleOnlyAccountException()
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("motdepasse1"))
        vm.onEvent(LoginEvent.SubmitSignIn)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginError.GOOGLE_ACCOUNT, vm.state.value.errorMessageKey)
    }

    @Test
    fun `creation de compte sur une adresse Google - message clair`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signUpWithEmail(any(), any()) } returns SignUpOutcome.REGISTERED_WITH_GOOGLE
        val vm = LoginViewModel(repo, config())
        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("motdepasse1"))
        vm.onEvent(LoginEvent.SubmitSignUp)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LoginError.GOOGLE_ACCOUNT, vm.state.value.errorMessageKey)
        assertNull(vm.state.value.confirmationEmail)
    }
}

private fun config(webClientId: String = "web-client.apps.googleusercontent.com") =
    SupabaseConfig("https://example.supabase.co", "anon", webClientId)
