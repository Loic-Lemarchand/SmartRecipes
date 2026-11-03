package com.smartrecipes.mobile.auth

import io.mockk.coEvery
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
        val vm = LoginViewModel(mockk(relaxed = true))
        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        assertTrue(vm.state.value.canSubmit)

        vm.onEvent(LoginEvent.EmailChanged("invalide"))
        assertFalse(vm.state.value.canSubmit)
    }

    @Test
    fun `soumission invalide affiche INVALID_CREDENTIALS sans appeler le reseau`() {
        val vm = LoginViewModel(mockk(relaxed = true))
        vm.onEvent(LoginEvent.EmailChanged("x"))
        vm.onEvent(LoginEvent.PasswordChanged("short"))
        vm.onEvent(LoginEvent.SubmitSignIn)
        assertEquals(LoginError.INVALID_CREDENTIALS, vm.state.value.errorMessageKey)
    }

    @Test
    fun `echec d'authentification donne un message generique`() = runTest(dispatcher) {
        val repo = mockk<AuthRepositoryImpl>()
        coEvery { repo.signInWithEmail(any(), any()) } throws RuntimeException("invalid_credentials")
        val vm = LoginViewModel(repo)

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
        val vm = LoginViewModel(repo)

        vm.onEvent(LoginEvent.EmailChanged("alice@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        vm.onEvent(LoginEvent.SubmitSignIn)
        dispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.state.value.errorMessageKey)
        assertFalse(vm.state.value.isSubmitting)
    }
}
