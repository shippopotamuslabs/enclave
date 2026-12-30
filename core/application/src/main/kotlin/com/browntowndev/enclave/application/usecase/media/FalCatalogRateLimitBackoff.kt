package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of running one Fal catalog call through [FalCatalogRateLimitBackoff]. */
sealed interface FalCatalogCallOutcome<out T> {
    data class Success<T>(
        val value: T,
    ) : FalCatalogCallOutcome<T>

    data class BackoffActive(
        val remainingMs: Long,
    ) : FalCatalogCallOutcome<Nothing>

    data class Failed(
        val error: ApiModelCatalogException,
    ) : FalCatalogCallOutcome<Nothing>
}

/**
 * Shared thread-safe cooldown tracker for Fal catalog rate limits: own-bucket
 * 429s apply across all credentials (per-uid bucket), while upstream 429s are
 * scoped per credential key so one key's limit never hides unaffected keys.
 */
@Singleton
class FalCatalogRateLimitBackoff
    @Inject
    constructor(
        private val clock: Clock,
    ) {
        private val ownBucketUntilMs = AtomicLong(0L)
        private val upstreamUntilByCredential = ConcurrentHashMap<String, AtomicLong>()

        fun isRateLimited(credential: String? = null): Boolean = remainingMs(credential) > 0L

        fun remainingMs(credential: String? = null): Long {
            val now = clock.currentTimeMillis()
            val ownRemaining = (ownBucketUntilMs.get() - now).coerceAtLeast(0L)
            if (credential == null) return ownRemaining
            val upstreamRemaining =
                ((upstreamUntilByCredential[credential]?.get() ?: 0L) - now).coerceAtLeast(0L)
            return maxOf(ownRemaining, upstreamRemaining)
        }

        fun record(
            retryAfterMs: Long?,
            credential: String? = null,
            isUpstream: Boolean = false,
        ) {
            val now = clock.currentTimeMillis()
            val delayMs = normalizedRetryAfterMs(retryAfterMs)
            val deadline =
                if (Long.MAX_VALUE - now < delayMs) Long.MAX_VALUE else now + delayMs
            val target =
                if (isUpstream && credential != null) {
                    upstreamUntilByCredential.computeIfAbsent(credential) { AtomicLong(0L) }
                } else {
                    ownBucketUntilMs
                }
            target.updateAndGet { current -> maxOf(current, deadline) }
        }

        suspend fun <T> runGuarded(
            credential: String? = null,
            block: suspend () -> T,
        ): FalCatalogCallOutcome<T> {
            val remaining = remainingMs(credential)
            if (remaining > 0L) {
                return FalCatalogCallOutcome.BackoffActive(remaining)
            }
            return try {
                FalCatalogCallOutcome.Success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiModelCatalogException) {
                if (e.errorCode == ApiModelCatalogErrorCode.RATE_LIMITED) {
                    record(
                        retryAfterMs = e.retryAfterMs,
                        credential = credential,
                        isUpstream = e.isUpstreamRateLimit,
                    )
                }
                FalCatalogCallOutcome.Failed(e)
            }
        }

        companion object {
            private const val DEFAULT_BACKOFF_MS = 30_000L
            private const val MIN_BACKOFF_MS = 1_000L
            private const val MAX_BACKOFF_MS = 15 * 60_000L

            fun normalizedRetryAfterMs(retryAfterMs: Long?): Long =
                (retryAfterMs ?: DEFAULT_BACKOFF_MS).coerceIn(MIN_BACKOFF_MS, MAX_BACKOFF_MS)
        }
    }
