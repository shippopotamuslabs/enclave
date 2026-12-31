@file:Suppress("ForbiddenMockKInTests") // FirebaseAuth/FirebaseUser are third-party SDK classes; MockK is used only for them.

package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FirebaseIdTokenCacheTest {
    @Test
    fun `refresh preserves existing cached token and warns when provider returns null`() =
        runTest {
            withRecordingDebugLog { logging ->
                var nextToken: String? = "token-1"
                val cache = FirebaseIdTokenCache(FirebaseIdTokenProvider { nextToken })

                cache.refresh()
                assertEquals("token-1", cache.cachedToken())

                nextToken = null
                cache.refresh()

                assertEquals("token-1", cache.cachedToken())
                assertTrue(logging.warningCalls.any { it.second.contains("returned null") })
            }
        }

    @Test
    fun `IdTokenListener clears cached token on sign-out and warns`() =
        runTest {
            withRecordingDebugLog { logging ->
                val listenerSlot = slot<FirebaseAuth.IdTokenListener>()
                val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
                every { firebaseAuth.currentUser } returns null
                every { firebaseAuth.addIdTokenListener(capture(listenerSlot)) } returns Unit

                val cache = FirebaseIdTokenCache(FirebaseIdTokenProvider { "token-1" })
                cache.refresh()
                assertEquals("token-1", cache.cachedToken())

                cache.start(firebaseAuth)
                listenerSlot.captured.onIdTokenChanged(firebaseAuth)

                assertNull(cache.cachedToken())
                assertTrue(logging.warningCalls.any { it.second.contains("signed out") })
            }
        }

    @Test
    fun `IdTokenListener triggers refresh on token rotation`() =
        runTest {
            var token = "token-1"
            val listenerSlot = slot<FirebaseAuth.IdTokenListener>()
            val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
            val user = mockk<FirebaseUser>(relaxed = true)
            every { firebaseAuth.currentUser } returns user
            every { firebaseAuth.addIdTokenListener(capture(listenerSlot)) } returns Unit

            val cache = FirebaseIdTokenCache(FirebaseIdTokenProvider { token })
            cache.start(firebaseAuth)

            token = "token-2"
            listenerSlot.captured.onIdTokenChanged(firebaseAuth)
            // Drain background refresh deterministically by awaiting the provider contract directly.
            cache.refresh()

            assertEquals("token-2", cache.cachedToken())
            assertEquals("Bearer token-2", cache.authorizationHeader())
        }

    @Test
    fun `export with empty cache while signed in forces one refresh and returns fresh header`() {
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val provider = CountingTokenProvider(idTokenResult = null, freshResult = freshToken)
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        cache.start(signedInAuth())

        assertNull(cache.authorizationHeader())
        val header = cache.authorizationHeaderForExport()

        assertEquals("Bearer $freshToken", header)
        assertEquals(1, provider.freshCalls)
    }

    @Test
    fun `export with expired cached token forces one refresh and reuses the fresh token`() {
        val expiredToken = jwtExpiringAt(NOW_MS - 60_000L)
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val provider = CountingTokenProvider(idTokenResult = expiredToken, freshResult = freshToken)
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        runBlocking { cache.refresh() }
        assertEquals(0, provider.freshCalls)

        val header = cache.authorizationHeaderForExport()

        assertEquals("Bearer $freshToken", header)
        assertEquals(1, provider.freshCalls)

        val secondHeader = cache.authorizationHeaderForExport()

        assertEquals("Bearer $freshToken", secondHeader)
        assertEquals(1, provider.freshCalls)
    }

    @Test
    fun `export with imminently expiring cached token forces one refresh`() {
        val imminentToken = jwtExpiringAt(NOW_MS + 120_000L)
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val provider = CountingTokenProvider(idTokenResult = imminentToken, freshResult = freshToken)
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        runBlocking { cache.refresh() }

        val header = cache.authorizationHeaderForExport()

        assertEquals("Bearer $freshToken", header)
        assertEquals(1, provider.freshCalls)
    }

    @Test
    fun `export with empty cache while signed out returns empty header and never forces refresh`() {
        val provider = CountingTokenProvider(idTokenResult = null, freshResult = null)
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })

        val header = cache.authorizationHeaderForExport()

        assertNull(header)
        assertEquals(0, provider.freshCalls)
        assertEquals(0, provider.idTokenCalls)
    }

    @Test
    fun `export when forced refresh fails keeps previous token with one attempt and no token in logs`() =
        withRecordingDebugLog { logging ->
            val expiredToken = jwtExpiringAt(NOW_MS - 60_000L)
            val provider =
                CountingTokenProvider(
                    idTokenResult = expiredToken,
                    freshResult = jwtExpiringAt(NOW_MS + 3_600_000L),
                    freshFailure = IOException("net down"),
                )
            val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
            runBlocking { cache.refresh() }

            val header = cache.authorizationHeaderForExport()

            assertEquals("Bearer $expiredToken", header)
            assertEquals(expiredToken, cache.cachedToken())
            assertEquals(1, provider.freshCalls)
            assertTrue(logging.warningCalls.any { it.second.contains("Failed to refresh") })
            assertTrue(logging.warningCalls.none { it.second.contains(expiredToken) })
        }

    private class CountingTokenProvider(
        private val idTokenResult: String?,
        private val freshResult: String?,
        private val freshFailure: Throwable? = null,
    ) : FirebaseIdTokenProvider {
        var idTokenCalls = 0
        var freshCalls = 0

        override suspend fun idToken(): String? {
            idTokenCalls += 1
            return idTokenResult
        }

        override suspend fun freshIdToken(): String? {
            freshCalls += 1
            freshFailure?.let { throw it }
            return freshResult
        }
    }

    private fun signedInAuth(): FirebaseAuth {
        val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
        val user = mockk<FirebaseUser>(relaxed = true)
        every { firebaseAuth.currentUser } returns user
        val listenerSlot = slot<FirebaseAuth.IdTokenListener>()
        every { firebaseAuth.addIdTokenListener(capture(listenerSlot)) } returns Unit
        return firebaseAuth
    }

    private fun jwtExpiringAt(expiresAtMs: Long): String {
        fun segment(value: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
        return "${segment("{\"alg\":\"none\"}")}.${segment("{\"exp\":${expiresAtMs / 1000}}")}.signature"
    }

    private companion object {
        const val NOW_MS = 1_700_000_000_000L
    }
}
