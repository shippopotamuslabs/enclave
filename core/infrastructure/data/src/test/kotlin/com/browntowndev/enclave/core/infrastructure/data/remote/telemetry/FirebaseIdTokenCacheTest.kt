@file:Suppress("ForbiddenMockKInTests") // FirebaseAuth/FirebaseUser are third-party SDK classes; MockK is used only for them.

package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.ArrayDeque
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

    @Test
    fun `concurrent exports coalesce into one forced refresh`() {
        val expiredToken = jwtExpiringAt(NOW_MS - 60_000L)
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val provider =
            CountingTokenProvider(
                idTokenResult = expiredToken,
                freshResult = freshToken,
                freshGate = gate,
                freshEntered = entered,
            )
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        runBlocking { cache.refresh() }

        val results = arrayOfNulls<String>(2)
        val first = Thread { results[0] = cache.authorizationHeaderForExport() }
        first.start()
        runBlocking { withTimeout(10_000) { entered.await() } }
        val second = Thread { results[1] = cache.authorizationHeaderForExport() }
        second.start()
        awaitCondition {
            second.state == Thread.State.WAITING || second.state == Thread.State.TIMED_WAITING
        }
        gate.complete(Unit)
        first.join(10_000)
        second.join(10_000)

        assertEquals("Bearer $freshToken", results[0])
        assertEquals("Bearer $freshToken", results[1])
        assertEquals(1, provider.freshCalls)
    }

    @Test
    fun `export timeout returns expired header while refresh continues and later stores fresh token`() {
        val expiredToken = jwtExpiringAt(NOW_MS - 60_000L)
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val gate = CompletableDeferred<Unit>()
        val provider =
            CountingTokenProvider(idTokenResult = expiredToken, freshResult = freshToken, freshGate = gate)
        val cache =
            FirebaseIdTokenCache(provider, nowMillis = { NOW_MS }, exportRefreshTimeoutMs = 100L)
        runBlocking { cache.refresh() }

        val header = cache.authorizationHeaderForExport()

        assertEquals("Bearer $expiredToken", header)
        awaitCondition { provider.freshCalls == 1 }
        assertEquals(1, provider.freshCalls)
        assertEquals(expiredToken, cache.cachedToken())

        gate.complete(Unit)
        awaitCondition { cache.cachedToken() == freshToken }
        assertEquals(freshToken, cache.cachedToken())
    }

    @Test
    fun `failed forced refresh enters cooldown and retries after sixty seconds`() {
        var now = NOW_MS
        val expiredToken = jwtExpiringAt(NOW_MS - 60_000L)
        val provider =
            CountingTokenProvider(
                idTokenResult = expiredToken,
                freshResult = jwtExpiringAt(NOW_MS + 3_600_000L),
                freshFailure = IOException("net down"),
            )
        val cache = FirebaseIdTokenCache(provider, nowMillis = { now })
        runBlocking { cache.refresh() }

        assertEquals("Bearer $expiredToken", cache.authorizationHeaderForExport())
        assertEquals(1, provider.freshCalls)
        assertEquals("Bearer $expiredToken", cache.authorizationHeaderForExport())
        assertEquals(1, provider.freshCalls)

        now = NOW_MS + 61_000L
        assertEquals("Bearer $expiredToken", cache.authorizationHeaderForExport())
        assertEquals(2, provider.freshCalls)
    }

    @Test
    fun `empty cache forced refresh failure returns null and enters cooldown`() {
        val provider =
            CountingTokenProvider(
                idTokenResult = null,
                freshResult = null,
                freshFailure = IOException("net down"),
            )
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        cache.start(signedInAuth())

        assertNull(cache.authorizationHeaderForExport())
        assertEquals(1, provider.freshCalls)
        assertNull(cache.authorizationHeaderForExport())
        assertEquals(1, provider.freshCalls)
    }

    @Test
    fun `sign-in for a different user during refresh discards the previous user token`() {
        val tokenA = jwtExpiringAt(NOW_MS + 3_600_000L)
        val tokenB = jwtExpiringAt(NOW_MS + 7_200_000L)
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val provider =
            CountingTokenProvider(
                idTokenResult = null,
                freshResult = null,
                idTokenResults = ArrayDeque(listOf(tokenA, tokenB)),
                idTokenGate = gate,
                idTokenEntered = entered,
            )
        val harness = authHarness()
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        cache.start(harness.firebaseAuth)
        runBlocking { withTimeout(10_000) { entered.await() } }

        harness.currentUserValue = harness.userB
        harness.fireIdTokenChanged()

        gate.complete(Unit)
        awaitCondition { cache.cachedToken() == tokenB }
        assertEquals(tokenB, cache.cachedToken())
    }

    @Test
    fun `sign-out during refresh discards the in-flight token`() {
        val tokenA = jwtExpiringAt(NOW_MS + 3_600_000L)
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
        val provider =
            CountingTokenProvider(
                idTokenResult = tokenA,
                freshResult = null,
                idTokenGate = gate,
                idTokenEntered = entered,
                idTokenReturned = returned,
            )
        val harness = authHarness()
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        cache.start(harness.firebaseAuth)
        runBlocking { withTimeout(10_000) { entered.await() } }

        harness.currentUserValue = null
        harness.fireIdTokenChanged()
        assertNull(cache.cachedToken())

        gate.complete(Unit)
        runBlocking { withTimeout(10_000) { returned.await() } }
        // The released refresh attempts its store right after the provider
        // returns; poll briefly and keep asserting the cache stays empty.
        val deadline = System.currentTimeMillis() + 1_000
        while (System.currentTimeMillis() < deadline) {
            assertNull(cache.cachedToken())
            Thread.sleep(20)
        }
        assertNull(cache.cachedToken())
    }

    @Test
    fun `oversized JWT expiry is treated as immediately stale`() {
        val oversized = jwtWithExpSeconds(Long.MAX_VALUE)
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val provider = CountingTokenProvider(idTokenResult = oversized, freshResult = freshToken)
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        runBlocking { cache.refresh() }
        assertEquals(oversized, cache.cachedToken())

        assertEquals("Bearer $freshToken", cache.authorizationHeaderForExport())
        assertEquals(1, provider.freshCalls)
    }

    @Test
    fun `malformed JWT payload is treated as immediately stale`() {
        val malformed = "header.!!!not-base64!!!.signature"
        val freshToken = jwtExpiringAt(NOW_MS + 3_600_000L)
        val provider = CountingTokenProvider(idTokenResult = malformed, freshResult = freshToken)
        val cache = FirebaseIdTokenCache(provider, nowMillis = { NOW_MS })
        runBlocking { cache.refresh() }
        assertEquals(malformed, cache.cachedToken())

        assertEquals("Bearer $freshToken", cache.authorizationHeaderForExport())
        assertEquals(1, provider.freshCalls)
    }

    private fun awaitCondition(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                break
            }
            Thread.sleep(10)
        }
    }

    private class CountingTokenProvider(
        private val idTokenResult: String?,
        private val freshResult: String?,
        private val freshFailure: Throwable? = null,
        private val idTokenResults: ArrayDeque<String>? = null,
        private val freshGate: CompletableDeferred<Unit>? = null,
        private val idTokenGate: CompletableDeferred<Unit>? = null,
        private val freshEntered: CompletableDeferred<Unit>? = null,
        private val idTokenEntered: CompletableDeferred<Unit>? = null,
        private val idTokenReturned: CompletableDeferred<Unit>? = null,
    ) : FirebaseIdTokenProvider {
        @Volatile
        var idTokenCalls = 0

        @Volatile
        var freshCalls = 0

        private val resultsLock = Any()

        override suspend fun idToken(): String? {
            // Pop at entry so call order, not wakeup order, picks the result.
            val result: String? =
                synchronized(resultsLock) {
                    idTokenCalls += 1
                    if (idTokenResults != null && idTokenResults.isNotEmpty()) {
                        idTokenResults.removeFirst()
                    } else {
                        idTokenResult
                    }
                }
            idTokenEntered?.complete(Unit)
            idTokenGate?.await()
            idTokenReturned?.complete(Unit)
            return result
        }

        override suspend fun freshIdToken(): String? {
            freshCalls += 1
            freshEntered?.complete(Unit)
            freshGate?.await()
            freshFailure?.let { throw it }
            return freshResult
        }
    }

    private class AuthHarness(
        val firebaseAuth: FirebaseAuth,
        private val listenerSlot: CapturingSlot<FirebaseAuth.IdTokenListener>,
        var currentUserValue: FirebaseUser?,
        val userA: FirebaseUser,
        val userB: FirebaseUser,
    ) {
        fun fireIdTokenChanged() {
            listenerSlot.captured.onIdTokenChanged(firebaseAuth)
        }
    }

    private fun authHarness(): AuthHarness {
        val listenerSlot = slot<FirebaseAuth.IdTokenListener>()
        val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
        val userA = mockk<FirebaseUser>(relaxed = true)
        val userB = mockk<FirebaseUser>(relaxed = true)
        every { userA.uid } returns "user-a"
        every { userB.uid } returns "user-b"
        val harness = AuthHarness(firebaseAuth, listenerSlot, userA, userA, userB)
        every { firebaseAuth.currentUser } answers { harness.currentUserValue }
        every { firebaseAuth.addIdTokenListener(capture(listenerSlot)) } returns Unit
        return harness
    }

    private fun signedInAuth(): FirebaseAuth {
        val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
        val user = mockk<FirebaseUser>(relaxed = true)
        every { firebaseAuth.currentUser } returns user
        val listenerSlot = slot<FirebaseAuth.IdTokenListener>()
        every { firebaseAuth.addIdTokenListener(capture(listenerSlot)) } returns Unit
        return firebaseAuth
    }

    private fun jwtExpiringAt(expiresAtMs: Long): String = jwtWithExpSeconds(expiresAtMs / 1000)

    private fun jwtWithExpSeconds(expSeconds: Long): String {
        fun segment(value: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
        return "${segment("{\"alg\":\"none\"}")}.${segment("{\"exp\":$expSeconds}")}.signature"
    }

    private companion object {
        const val NOW_MS = 1_700_000_000_000L
    }
}
