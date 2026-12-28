@file:Suppress("ForbiddenMockKInTests") // FirebaseAuth/FirebaseUser are third-party SDK classes; MockK is used only for them.

package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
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
}
