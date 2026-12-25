package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import kotlinx.coroutines.CompletableDeferred

class FakeCheckoutSessionPort(
    seededResult: Result<String> = Result.success(DEFAULT_CHECKOUT_URL),
) : CheckoutSessionPort {
    var result: Result<String> = seededResult
    var shouldFail: Boolean = false
    var callCount: Int = 0
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun createCheckoutUrl(): Result<String> {
        callCount++
        gate?.await()
        return if (shouldFail) {
            Result.failure(IllegalStateException("Simulated checkout failure"))
        } else {
            result
        }
    }

    fun clear() {
        result = Result.success(DEFAULT_CHECKOUT_URL)
        shouldFail = false
        callCount = 0
        gate = null
    }

    companion object {
        const val DEFAULT_CHECKOUT_URL = "https://checkout.example/session"
    }
}
