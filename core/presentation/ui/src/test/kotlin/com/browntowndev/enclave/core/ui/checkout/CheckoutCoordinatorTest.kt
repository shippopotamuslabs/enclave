package com.browntowndev.enclave.core.ui.checkout

import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Shared checkout semantics (ENC-1375): the scenarios both the paywall and
 * the onboarding plan step depend on. Surface-specific suites
 * (PaywallViewModelTest, onboarding ENC1453) stay as delegation regressions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutCoordinatorTest {
    private class Harness(
        var startResult: suspend () -> Result<String> = { Result.success(TEST_URL) },
    ) {
        var starting = false
        var error: String? = null
        var retryCount = 0
        var startCount = 0
        var reported: Exception? = null

        fun coordinator(scope: kotlinx.coroutines.CoroutineScope) =
            CheckoutCoordinator(
                scope = scope,
                startCheckout = {
                    startCount++
                    startResult()
                },
                retryEntitlement = { retryCount++ },
                applyCheckoutState = { starting, error ->
                    this.starting = starting
                    this.error = error
                },
                onStartException = { reported = it },
            )
    }

    @Test
    fun `subscribe success emits the checkout url and clears starting`() =
        runTest {
            val harness = Harness()
            val coordinator = harness.coordinator(this)
            coordinator.checkoutUrlEvents.test {
                coordinator.subscribe()
                assertEquals(TEST_URL, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(harness.starting)
            assertNull(harness.error)
        }

    @Test
    fun `subscribe failure shows the no-charge error and emits nothing`() =
        runTest {
            val harness = Harness(startResult = { Result.failure(RuntimeException("boom")) })
            val coordinator = harness.coordinator(this)
            coordinator.checkoutUrlEvents.test {
                coordinator.subscribe()
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(harness.starting)
            assertEquals(CheckoutCoordinator.START_CHECKOUT_ERROR_MESSAGE, harness.error)
            assertNull(harness.reported)
        }

    @Test
    fun `throwing start reports the exception and shows the no-charge error`() =
        runTest {
            val failure = RuntimeException("thrown")
            val harness = Harness(startResult = { throw failure })
            val coordinator = harness.coordinator(this)
            coordinator.subscribe()
            advanceUntilIdle()
            assertEquals(failure, harness.reported)
            assertEquals(CheckoutCoordinator.START_CHECKOUT_ERROR_MESSAGE, harness.error)
            assertFalse(harness.starting)
        }

    @Test
    fun `second subscribe while starting is ignored`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val harness =
                Harness(
                    startResult = {
                        gate.await()
                        Result.success(TEST_URL)
                    },
                )
            val coordinator = harness.coordinator(this)
            coordinator.checkoutUrlEvents.test {
                coordinator.subscribe()
                coordinator.subscribe()
                gate.complete(Unit)
                assertEquals(TEST_URL, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, harness.startCount)
        }

    @Test
    fun `invalidate during checkout drops the stale success`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val harness =
                Harness(
                    startResult = {
                        gate.await()
                        Result.success(TEST_URL)
                    },
                )
            val coordinator = harness.coordinator(this)
            coordinator.checkoutUrlEvents.test {
                coordinator.subscribe()
                coordinator.invalidate()
                gate.complete(Unit)
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(harness.starting)
            assertNull(harness.error)
        }

    @Test
    fun `resume after checkout retries entitlement exactly once`() =
        runTest {
            val harness = Harness()
            val coordinator = harness.coordinator(this)
            coordinator.onResume()
            assertEquals(0, harness.retryCount)

            coordinator.subscribe()
            advanceUntilIdle()
            coordinator.onResume()
            assertEquals(1, harness.retryCount)
            coordinator.onResume()
            assertEquals(1, harness.retryCount)
        }

    @Test
    fun `checkout open failure shows its error and suppresses the resume retry`() =
        runTest {
            val harness = Harness()
            val coordinator = harness.coordinator(this)
            coordinator.subscribe()
            advanceUntilIdle()
            coordinator.onCheckoutOpenFailed()
            assertEquals(CheckoutCoordinator.OPEN_CHECKOUT_ERROR_MESSAGE, harness.error)
            coordinator.onResume()
            assertEquals(0, harness.retryCount)
        }

    @Test
    fun `invalidate clears starting and error`() =
        runTest {
            val harness = Harness(startResult = { Result.failure(RuntimeException("boom")) })
            val coordinator = harness.coordinator(this)
            coordinator.subscribe()
            advanceUntilIdle()
            assertTrue(harness.error != null)
            coordinator.invalidate()
            assertFalse(harness.starting)
            assertNull(harness.error)
        }

    private companion object {
        const val TEST_URL = "https://checkout.example/session"
    }
}
