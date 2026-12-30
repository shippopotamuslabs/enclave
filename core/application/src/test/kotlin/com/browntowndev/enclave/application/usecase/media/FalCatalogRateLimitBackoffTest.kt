package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.testing.TestClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class FalCatalogRateLimitBackoffTest {
    @Test
    fun `clamps minimum backoff to 1s and preserves longer active deadline`() {
        val clock = TestClock(10_000L)
        val backoff = FalCatalogRateLimitBackoff(clock)

        backoff.record(retryAfterMs = 0L)
        assertEquals(1_000L, backoff.remainingMs())

        backoff.record(retryAfterMs = 60_000L)
        assertEquals(60_000L, backoff.remainingMs())

        // Shorter 429 must not shorten an active longer window.
        backoff.record(retryAfterMs = 5_000L)
        assertEquals(60_000L, backoff.remainingMs())
    }

    @Test
    fun `normalizedRetryAfterMs applies the null default and clamps to bounds`() {
        assertEquals(30_000L, FalCatalogRateLimitBackoff.normalizedRetryAfterMs(null))
        assertEquals(1_000L, FalCatalogRateLimitBackoff.normalizedRetryAfterMs(0L))
        assertEquals(1_200L, FalCatalogRateLimitBackoff.normalizedRetryAfterMs(1_200L))
        assertEquals(15 * 60_000L, FalCatalogRateLimitBackoff.normalizedRetryAfterMs(Long.MAX_VALUE))
    }

    @Test
    fun `upstream 429 cooldown is scoped per credential while own-bucket is global`() {
        val clock = TestClock(1_000L)
        val backoff = FalCatalogRateLimitBackoff(clock)

        backoff.record(retryAfterMs = 20_000L, credential = "vaulted:cred-a", isUpstream = true)
        assertTrue(backoff.isRateLimited("vaulted:cred-a"))
        assertFalse(backoff.isRateLimited("vaulted:cred-b"))
        assertFalse(backoff.isRateLimited(""))

        backoff.record(retryAfterMs = 15_000L, credential = "vaulted:cred-a", isUpstream = false)
        assertTrue(backoff.isRateLimited("vaulted:cred-b"))
        assertTrue(backoff.isRateLimited(""))
    }

    @Test
    fun `runGuarded rethrows CancellationException and records RATE_LIMITED`() =
        runTest {
            val clock = TestClock(1_000L)
            val backoff = FalCatalogRateLimitBackoff(clock)

            assertFailsWith<CancellationException> {
                backoff.runGuarded(credential = "") { throw CancellationException("cancel") }
            }
            val failed =
                backoff.runGuarded(credential = "") {
                    throw ApiModelCatalogException(
                        errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                        message = "429",
                        retryAfterMs = 10_000L,
                    )
                }
            assertTrue(failed is FalCatalogCallOutcome.Failed)
            assertTrue(backoff.runGuarded(credential = "") { "ok" } is FalCatalogCallOutcome.BackoffActive)
        }
}
