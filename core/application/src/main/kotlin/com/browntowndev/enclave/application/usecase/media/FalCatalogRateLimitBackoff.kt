package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.domain.util.Clock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared thread-safe cooldown tracker for the per-uid Fal catalog rate-limit
 * bucket so Settings and pickers honor the same `Retry-After` window without
 * bursting retries across surfaces or credentials.
 */
@Singleton
class FalCatalogRateLimitBackoff
    @Inject
    constructor(
        private val clock: Clock,
    ) {
        private val rateLimitedUntilMs = AtomicLong(0L)

        fun isRateLimited(): Boolean = clock.currentTimeMillis() < rateLimitedUntilMs.get()

        fun remainingMs(): Long = (rateLimitedUntilMs.get() - clock.currentTimeMillis()).coerceAtLeast(0L)

        fun record(retryAfterMs: Long?) {
            val now = clock.currentTimeMillis()
            val delayMs = (retryAfterMs ?: DEFAULT_BACKOFF_MS).coerceIn(MIN_BACKOFF_MS, MAX_BACKOFF_MS)
            val deadline =
                if (Long.MAX_VALUE - now < delayMs) Long.MAX_VALUE else now + delayMs
            rateLimitedUntilMs.updateAndGet { current -> maxOf(current, deadline) }
        }

        private companion object {
            const val DEFAULT_BACKOFF_MS = 30_000L
            const val MIN_BACKOFF_MS = 1_000L
            const val MAX_BACKOFF_MS = 15 * 60_000L
        }
    }
