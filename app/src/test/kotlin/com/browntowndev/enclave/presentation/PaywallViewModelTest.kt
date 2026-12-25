@file:Suppress("ForbiddenMockKInTests") // LogoutUseCase is a concrete 13-collaborator use case with no lightweight fake; MockK records its invoke only.

package com.browntowndev.enclave.presentation

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {
    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

    private class FakeCheckoutSessionPort(
        var result: Result<String>,
    ) : CheckoutSessionPort {
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun createCheckoutUrl(): Result<String> {
            gate?.await()
            return result
        }
    }

    private var logoutCallCount = 0

    private fun viewModel(
        checkoutPort: FakeCheckoutSessionPort,
        logoutResult: Result<Unit> = Result.success(Unit),
    ): PaywallViewModel {
        logoutCallCount = 0
        val logoutUseCase = mockk<LogoutUseCase>()
        coEvery { logoutUseCase() } answers {
            logoutCallCount++
            logoutResult
        }
        return PaywallViewModel(
            startCheckoutSessionUseCase = StartCheckoutSessionUseCase(checkoutPort),
            logoutUseCase = logoutUseCase,
        )
    }

    private fun viewModel(
        checkoutResult: Result<String>,
        logoutResult: Result<Unit> = Result.success(Unit),
    ): PaywallViewModel = viewModel(FakeCheckoutSessionPort(checkoutResult), logoutResult)

    @Test
    fun `subscribe success emits the checkout url as an event`() =
        runTest {
            val viewModel = viewModel(Result.success("https://checkout.example/session"))
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                assertEquals("https://checkout.example/session", awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `subscribe failure shows an error and stays on the paywall`() =
        runTest {
            val viewModel = viewModel(Result.failure(RuntimeException("boom")))
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals("Could not start checkout. Please try again.", viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `checkout open failure shows its error`() =
        runTest {
            val viewModel = viewModel(Result.success("https://checkout.example/session"))
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            viewModel.onCheckoutOpenFailed()
            assertEquals(
                "Could not open checkout. No charge was made. Please try again.",
                viewModel.uiState.value.errorMessage,
            )
        }

    @Test
    fun `sign out during checkout drops the stale success`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val port = FakeCheckoutSessionPort(Result.success("https://checkout.example/session")).apply { this.gate = gate }
            val viewModel = viewModel(port)
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                viewModel.onSignOutClick()
                gate.complete(Unit)
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(1, logoutCallCount)
        }

    @Test
    fun `sign out clears a prior checkout error`() =
        runTest {
            val viewModel = viewModel(Result.failure(RuntimeException("boom")))
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals("Could not start checkout. Please try again.", viewModel.uiState.value.errorMessage)
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.isStartingCheckout)
        }

    @Test
    fun `sign out invokes logout`() =
        runTest {
            val viewModel = viewModel(Result.success("https://checkout.example/session"))
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertEquals(1, logoutCallCount)
        }

    @Test
    fun `sign out failure shows an error`() =
        runTest {
            val viewModel =
                viewModel(
                    checkoutResult = Result.success("https://checkout.example/session"),
                    logoutResult = Result.failure(RuntimeException("boom")),
                )
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertEquals("Could not sign out. Please try again.", viewModel.uiState.value.errorMessage)
        }
}
