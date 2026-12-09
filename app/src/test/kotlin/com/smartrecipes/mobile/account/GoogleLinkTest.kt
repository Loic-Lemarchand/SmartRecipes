package com.smartrecipes.mobile.account

import com.smartrecipes.mobile.auth.GoogleSignInOutcome
import com.smartrecipes.shared.config.SupabaseConfig
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class GoogleLinkTest {

    private val dispatcher = StandardTestDispatcher()
    private val config = SupabaseConfig("https://example.supabase.co", "anon", "web-client")

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `codes d erreur d Auth traduits`() {
        val body = """{"code":422,"error_code":"identity_already_exists","msg":"Identity is already linked"}"""
        assertEquals("identity_already_exists", GoogleLinkError.codeOf(body))
        assertEquals(GoogleLinkError.ALREADY_USED, GoogleLinkError.of(GoogleLinkError.codeOf(body)))
        assertEquals(GoogleLinkError.UNAVAILABLE, GoogleLinkError.of("manual_linking_disabled"))
        assertEquals(GoogleLinkError.FAILED, GoogleLinkError.of(null))
        assertNull(GoogleLinkError.codeOf("pas du json"))
    }

    @Test
    fun `liaison reussie - adresse Google affichee`() = runTest(dispatcher) {
        val linker = mockk<GoogleLinker>()
        every { linker.linkedGoogleEmail() } returns null andThen "alice@gmail.com"
        coEvery { linker.link("jeton", "nonce") } returns null
        val vm = GoogleLinkViewModel(linker, config)
        vm.started()
        vm.onOutcome(GoogleSignInOutcome.Success("jeton", "nonce"))
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("alice@gmail.com", vm.state.value.linkedEmail)
        assertTrue(vm.state.value.justLinked)
        assertFalse(vm.state.value.linking)
    }

    @Test
    fun `compte Google deja utilise - message, rien de lie`() = runTest(dispatcher) {
        val linker = mockk<GoogleLinker>()
        every { linker.linkedGoogleEmail() } returns null
        coEvery { linker.link(any(), any()) } returns GoogleLinkError.ALREADY_USED
        val vm = GoogleLinkViewModel(linker, config)
        vm.onOutcome(GoogleSignInOutcome.Success("jeton", "nonce"))
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(GoogleLinkError.ALREADY_USED, vm.state.value.error)
        assertNull(vm.state.value.linkedEmail)
    }

    @Test
    fun `fenetre Google fermee - retour silencieux`() {
        val linker = mockk<GoogleLinker>()
        every { linker.linkedGoogleEmail() } returns null
        val vm = GoogleLinkViewModel(linker, config)
        vm.started()
        vm.onOutcome(GoogleSignInOutcome.Cancelled)
        assertFalse(vm.state.value.linking)
        assertNull(vm.state.value.error)
    }
}
