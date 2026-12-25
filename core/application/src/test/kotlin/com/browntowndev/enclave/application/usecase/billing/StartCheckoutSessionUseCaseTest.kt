package com.browntowndev.enclave.application.usecase.billing

import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StartCheckoutSessionUseCaseTest {
    private class FakeCheckoutSessionPort(
        var result: Result<String>,
    ) : CheckoutSessionPort {
        var callCount = 0

        override suspend fun createCheckoutUrl(): Result<String> {
            callCount++
            return result
        }
    }

    @Test
    fun `invoke returns the checkout url from the port`() =
        runTest {
            val port = FakeCheckoutSessionPort(Result.success("https://checkout.example/session"))
            val result = StartCheckoutSessionUseCase(port)()
            assertEquals("https://checkout.example/session", result.getOrThrow())
            assertEquals(1, port.callCount)
        }

    @Test
    fun `invoke propagates port failure`() =
        runTest {
            val failure = IllegalStateException("boom")
            val port = FakeCheckoutSessionPort(Result.failure(failure))
            val result = StartCheckoutSessionUseCase(port)()
            assertTrue(result.isFailure)
            assertEquals(failure, result.exceptionOrNull())
        }
}
