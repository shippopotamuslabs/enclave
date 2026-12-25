@file:Suppress("ForbiddenMockKInTests") // FirebaseFunctions/HttpsCallableReference are Firebase SDK types with no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.entitlement

import com.google.android.gms.tasks.Tasks
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FirebaseCheckoutSessionPortTest {
    @Test
    fun `createCheckoutUrl calls the callable and returns its url`() =
        runTest {
            val functions = mockk<FirebaseFunctions>()
            val callable = mockk<HttpsCallableReference>()
            every { functions.getHttpsCallable("createCheckoutSession") } returns callable
            every { callable.call(emptyMap<String, Any>()) } returns
                Tasks.forResult(callableResult(mapOf("url" to "https://checkout.example/session")))

            val url = FirebaseCheckoutSessionPort(functions).createCheckoutUrl().getOrThrow()

            assertEquals("https://checkout.example/session", url)
            verify { callable.call(emptyMap<String, Any>()) }
        }

    @Test
    fun `createCheckoutUrl fails when the response has no url`() =
        runTest {
            val functions = mockk<FirebaseFunctions>()
            val callable = mockk<HttpsCallableReference>()
            every { functions.getHttpsCallable("createCheckoutSession") } returns callable
            every { callable.call(emptyMap<String, Any>()) } returns
                Tasks.forResult(callableResult(emptyMap<String, Any>()))

            val outcome = FirebaseCheckoutSessionPort(functions).createCheckoutUrl()

            assertTrue(outcome.isFailure)
        }

    @Test
    fun `createCheckoutUrl fails when the response url is not https`() =
        runTest {
            val functions = mockk<FirebaseFunctions>()
            val callable = mockk<HttpsCallableReference>()
            every { functions.getHttpsCallable("createCheckoutSession") } returns callable
            every { callable.call(emptyMap<String, Any>()) } returns
                Tasks.forResult(callableResult(mapOf("url" to "http://checkout.example/session")))

            val outcome = FirebaseCheckoutSessionPort(functions).createCheckoutUrl()

            assertTrue(outcome.isFailure)
        }

    @Test
    fun `createCheckoutUrl fails when the callable fails`() =
        runTest {
            val functions = mockk<FirebaseFunctions>()
            val callable = mockk<HttpsCallableReference>()
            every { functions.getHttpsCallable("createCheckoutSession") } returns callable
            every { callable.call(emptyMap<String, Any>()) } returns
                Tasks.forException(RuntimeException("permission-denied"))

            val outcome = FirebaseCheckoutSessionPort(functions).createCheckoutUrl()

            assertTrue(outcome.isFailure)
        }

    private fun callableResult(data: Any?): HttpsCallableResult {
        val constructor = HttpsCallableResult::class.java.getDeclaredConstructor(Object::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(data)
    }
}
