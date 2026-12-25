@file:Suppress("ForbiddenMockKInTests") // LogoutUseCase is a concrete 13-collaborator use case with no lightweight fake; MockK records its invoke only.

package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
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
        override suspend fun createCheckoutUrl(): Result<String> = result
    }

    private var logoutCallCount = 0

    private fun viewModel(
        checkoutResult: Result<String>,
        logoutResult: Result<Unit> = Result.success(Unit),
    ): Pair<PaywallViewModel, LogoutUseCase> {
        logoutCallCount = 0
        val logoutUseCase = mockk<LogoutUseCase>()
        coEvery { logoutUseCase() } answers {
            logoutCallCount++
            logoutResult
        }
        val viewModel =
            PaywallViewModel(
                startCheckoutSessionUseCase = StartCheckoutSessionUseCase(FakeCheckoutSessionPort(checkoutResult)),
                logoutUseCase = logoutUseCase,
            )
        return viewModel to logoutUseCase
    }

    @Test
    fun `subscribe success exposes the checkout url`() =
        runTest {
            val (viewModel, _) = viewModel(Result.success("https://checkout.example/session"))
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals("https://checkout.example/session", viewModel.uiState.value.checkoutUrl)
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `subscribe failure shows an error and stays on the paywall`() =
        runTest {
            val (viewModel, _) = viewModel(Result.failure(RuntimeException("boom")))
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.checkoutUrl)
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals("Could not start checkout. Please try again.", viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `consumed checkout url clears`() =
        runTest {
            val (viewModel, _) = viewModel(Result.success("https://checkout.example/session"))
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            viewModel.onCheckoutUrlConsumed()
            assertNull(viewModel.uiState.value.checkoutUrl)
        }

    @Test
    fun `sign out invokes logout`() =
        runTest {
            val (viewModel, _) = viewModel(Result.success("https://checkout.example/session"))
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertEquals(1, logoutCallCount)
        }

    @Test
    fun `sign out failure shows an error`() =
        runTest {
            val (viewModel, _) =
                viewModel(
                    checkoutResult = Result.success("https://checkout.example/session"),
                    logoutResult = Result.failure(RuntimeException("boom")),
                )
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertEquals("Could not sign out. Please try again.", viewModel.uiState.value.errorMessage)
        }
}
