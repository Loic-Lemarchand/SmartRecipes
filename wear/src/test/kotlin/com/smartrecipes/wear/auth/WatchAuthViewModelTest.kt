package com.smartrecipes.wear.auth

import com.smartrecipes.shared.wearauth.AuthTokenStatus
import com.smartrecipes.shared.wearauth.WatchAuthManager.WatchAuthState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class WatchAuthViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeEach fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach fun tearDown() = Dispatchers.resetMain()

    private class FakeMessenger(var reach: PhoneReachability, private val sent: Boolean = true) : PhoneMessenger {
        var requests = 0
        override suspend fun phoneCapabilityState() = reach
        override suspend fun sendAuthRequest(deviceName: String): Boolean {
            requests++
            return sent
        }
    }

    private class FakeRedeemer(private val outcome: RedeemOutcome) : CodeRedeemer {
        val codes = mutableListOf<String>()
        override suspend fun redeem(code: String): RedeemOutcome {
            codes += code
            return outcome
        }
    }

    private fun vm(
        messenger: PhoneMessenger = FakeMessenger(PhoneReachability.REACHABLE),
        redeemer: CodeRedeemer = FakeRedeemer(RedeemOutcome.Success),
        session: Boolean = false
    ) = WatchAuthViewModel(messenger, redeemer, "Watch", hasValidSession = { session })

    /** Exécute les tâches prêtes sans avancer l'horloge virtuelle (le délai de 15 s ne part pas). */
    private fun runReady() = dispatcher.scheduler.runCurrent()

    @Test
    fun `session valide au demarrage mene a SignedIn`() = runTest(dispatcher) {
        val vm = vm(session = true)
        vm.start()
        runReady()
        assertTrue(vm.state.value is WatchAuthState.SignedIn)
    }

    @Test
    fun `aucune session, telephone absent mene a PhoneAbsent`() = runTest(dispatcher) {
        val vm = vm(messenger = FakeMessenger(PhoneReachability.NO_NODE))
        vm.start()
        runReady()
        assertTrue(vm.state.value is WatchAuthState.PhoneAbsent)
    }

    @Test
    fun `aucune session, telephone sans app mene a AppNotInstalled`() = runTest(dispatcher) {
        val vm = vm(messenger = FakeMessenger(PhoneReachability.NODE_WITHOUT_CAPABILITY))
        vm.start()
        runReady()
        assertTrue(vm.state.value is WatchAuthState.AppNotInstalled)
    }

    @Test
    fun `flux complet jusqu'a SignedIn avec le code recu`() = runTest(dispatcher) {
        val redeemer = FakeRedeemer(RedeemOutcome.Success)
        val vm = vm(redeemer = redeemer)
        vm.start()
        runReady()
        assertTrue(vm.state.value is WatchAuthState.WaitingPhone)

        vm.onTokenReceived(AuthTokenStatus.OK, "code-123", 1L, null)
        runReady()
        assertTrue(vm.state.value is WatchAuthState.SignedIn)
        assertEquals(listOf("code-123"), redeemer.codes)
    }

    @Test
    fun `15 s sans reponse du telephone mene a TimedOut`() = runTest(dispatcher) {
        val vm = vm()
        vm.start()
        runReady()
        dispatcher.scheduler.advanceTimeBy(WatchAuthViewModel.WAIT_TIMEOUT_MILLIS - 1)
        runReady()
        assertTrue(vm.state.value is WatchAuthState.WaitingPhone)
        dispatcher.scheduler.advanceTimeBy(2)
        runReady()
        assertTrue(vm.state.value is WatchAuthState.TimedOut)
    }

    @Test
    fun `une reponse avant 15 s annule le delai`() = runTest(dispatcher) {
        val vm = vm()
        vm.start()
        runReady()
        vm.onTokenReceived(AuthTokenStatus.NOT_SIGNED_IN, null, null, null)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.state.value is WatchAuthState.NotSignedInOnPhone)
    }

    @Test
    fun `code invalide relance au plus 3 fois puis RetryExhausted`() = runTest(dispatcher) {
        val messenger = FakeMessenger(PhoneReachability.REACHABLE)
        val vm = vm(messenger = messenger, redeemer = FakeRedeemer(RedeemOutcome.CodeInvalid))
        vm.start()
        runReady()

        repeat(2) {
            vm.onTokenReceived(AuthTokenStatus.OK, "bad", 1L, null)
            runReady()
            // Relance automatique espacée de 1 s.
            dispatcher.scheduler.advanceTimeBy(WatchAuthViewModel.RETRY_DELAY_MILLIS + 1)
            runReady()
            assertTrue(vm.state.value is WatchAuthState.WaitingPhone)
        }
        vm.onTokenReceived(AuthTokenStatus.OK, "bad", 1L, null)
        runReady()
        assertTrue(vm.state.value is WatchAuthState.RetryExhausted)
        assertEquals(3, messenger.requests)
    }

    @Test
    fun `token OK non sollicite depuis PhoneAbsent connecte la montre`() = runTest(dispatcher) {
        val vm = vm(messenger = FakeMessenger(PhoneReachability.NO_NODE))
        vm.start()
        runReady()
        vm.onTokenReceived(AuthTokenStatus.OK, "auto", 1L, null)
        runReady()
        assertTrue(vm.state.value is WatchAuthState.SignedIn)
    }

    @Test
    fun `telephone redevenu joignable relance la demande`() = runTest(dispatcher) {
        val messenger = FakeMessenger(PhoneReachability.NO_NODE)
        val vm = vm(messenger = messenger)
        vm.start()
        runReady()
        messenger.reach = PhoneReachability.REACHABLE
        vm.onPhoneReachable()
        runReady()
        assertTrue(vm.state.value is WatchAuthState.WaitingPhone)
    }

    @Test
    fun `token recu en SignedIn est ignore`() = runTest(dispatcher) {
        val redeemer = FakeRedeemer(RedeemOutcome.Success)
        val vm = vm(redeemer = redeemer, session = true)
        vm.start()
        runReady()
        vm.onTokenReceived(AuthTokenStatus.OK, "ignored", 1L, null)
        runReady()
        assertTrue(vm.state.value is WatchAuthState.SignedIn)
        assertTrue(redeemer.codes.isEmpty())
    }

    @Test
    fun `logout depuis SignedIn relance une demande de connexion`() = runTest(dispatcher) {
        val vm = vm(session = true)
        vm.start()
        runReady()
        vm.onLogout()
        runReady()
        assertTrue(vm.state.value is WatchAuthState.WaitingPhone)
    }
}
