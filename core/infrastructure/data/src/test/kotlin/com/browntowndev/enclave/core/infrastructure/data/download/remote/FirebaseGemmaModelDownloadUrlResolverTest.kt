@file:Suppress("ForbiddenMockKInTests") // FirebaseFunctions/HttpsCallableReference are Firebase SDK types with no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.download.remote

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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class FirebaseGemmaModelDownloadUrlResolverTest {
    private val functions = mockk<FirebaseFunctions>()
    private lateinit var resolver: FirebaseGemmaModelDownloadUrlResolver

    @BeforeEach
    fun setup() {
        resolver = FirebaseGemmaModelDownloadUrlResolver(functions)
    }

    @Test
    fun `resolve sends fileName and parses url plus expiresAtMillis`() =
        runTest {
            val callable = mockk<HttpsCallableReference>()
            every {
                functions.getHttpsCallable(FirebaseGemmaModelDownloadUrlResolver.CALLABLE_NAME)
            } returns callable
            every { callable.call(mapOf("fileName" to "gemma-4-E4B-it.litertlm")) } returns
                Tasks.forResult(
                    callableResult(
                        mapOf(
                            "url" to "https://us.aws.cdn.hf.co/xet/gemma-4-E4B-it.litertlm?Expires=1796843902&Signature=test",
                            "expiresAtMillis" to 1_700_000_000_123L,
                        ),
                    ),
                )

            val result = resolver.resolveGemmaDownloadUrl("gemma-4-E4B-it.litertlm")

            assertEquals(
                "https://us.aws.cdn.hf.co/xet/gemma-4-E4B-it.litertlm?Expires=1796843902&Signature=test",
                result.url,
            )
            assertEquals(1_700_000_000_123L, result.expiresAtMillis)
            verify(exactly = 1) { callable.call(mapOf("fileName" to "gemma-4-E4B-it.litertlm")) }
        }

    @Test
    fun `resolve rejects response missing url`() =
        runTest {
            val callable = mockk<HttpsCallableReference>()
            every {
                functions.getHttpsCallable(FirebaseGemmaModelDownloadUrlResolver.CALLABLE_NAME)
            } returns callable
            every { callable.call(any()) } returns
                Tasks.forResult(callableResult(mapOf("expiresAtMillis" to 1L)))

            val error = runCatching { resolver.resolveGemmaDownloadUrl("gemma-4-E4B-it.litertlm") }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
        }

    @Test
    fun `resolve rejects response missing expiresAtMillis`() =
        runTest {
            val callable = mockk<HttpsCallableReference>()
            every {
                functions.getHttpsCallable(FirebaseGemmaModelDownloadUrlResolver.CALLABLE_NAME)
            } returns callable
            every { callable.call(any()) } returns
                Tasks.forResult(callableResult(mapOf("url" to "https://us.aws.cdn.hf.co/x")))

            val error = runCatching { resolver.resolveGemmaDownloadUrl("gemma-4-E4B-it.litertlm") }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
        }

    @Test
    fun `resolve propagates callable failure`() =
        runTest {
            val callable = mockk<HttpsCallableReference>()
            every {
                functions.getHttpsCallable(FirebaseGemmaModelDownloadUrlResolver.CALLABLE_NAME)
            } returns callable
            every { callable.call(any()) } returns Tasks.forException(RuntimeException("UNAVAILABLE"))

            val error = runCatching { resolver.resolveGemmaDownloadUrl("gemma-4-E4B-it.litertlm") }.exceptionOrNull()
            assertTrue(error is RuntimeException)
            assertEquals("UNAVAILABLE", error?.message)
        }

    // HttpsCallableResult's constructor is internal to the Functions SDK, so build
    // instances reflectively (same approach as FirebaseFunctionsException in the
    // FirestoreSyncFeedCallableClientTest precedent).
    private fun callableResult(data: Any?): HttpsCallableResult {
        val constructor = HttpsCallableResult::class.java.getDeclaredConstructor(Object::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(data)
    }
}
