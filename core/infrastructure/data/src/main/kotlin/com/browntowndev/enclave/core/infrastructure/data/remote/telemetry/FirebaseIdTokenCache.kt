package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Base64
import javax.inject.Singleton

/**
 * Cached Firebase ID token for export-time auth headers (ENC-313, ENC-1334).
 *
 * The OpenTelemetry header supplier runs on exporter threads, so the
 * fast path reads this cache without blocking. When a signed-in user
 * has no cached token yet or the cached token expires within the
 * skew window, [authorizationHeaderForExport] instead joins the
 * cache's single in-flight forced refresh on this cache's own IO
 * scope, bounded by [exportRefreshTimeoutMs]; concurrent exports share
 * that one attempt (the cac one-shot force-refresh shape, ENC-1312).
 * Skew refresh makes expiry races rare, not impossible: on
 * forced-refresh failure or timeout this returns the previous
 * (possibly expired) cached header, or null when the cache is empty.
 * A completed forced refresh also starts a cooldown that bounds how
 * often exports may force another one. Refresh failures keep the
 * previous token and its expiry; sign-out clears the cache.
 */
@Singleton
class FirebaseIdTokenCache(
    private val idTokenProvider: FirebaseIdTokenProvider,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val exportRefreshTimeoutMs: Long = DEFAULT_EXPORT_REFRESH_TIMEOUT_MS,
) {
    @Volatile
    private var cached: String? = null

    @Volatile
    private var cachedExpiresAtMs: Long? = null

    @Volatile
    private var hasSignedInUser = false

    @Volatile
    private var authGeneration = 0

    // Guarded by refreshLock; tracks the uid the generation belongs to
    // so a same-user hourly rotation does not bump the generation.
    @Volatile
    private var currentUserId: String? = null

    // Guarded by refreshLock where mutated; stamps forced-refresh
    // completions so exports observe a cooldown between attempts.
    @Volatile
    private var lastForcedRefreshCompletedAtMs: Long? = null

    private val refreshLock = Any()

    // Guarded by refreshLock; one forced refresh serves all exporters.
    private var inFlightForcedRefresh: Deferred<Unit>? = null

    // ENC-780: sanctioned per the rule's contract record - singleton token cache owns its refresh scope for its lifetime.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var listenerRegistered = false

    fun cachedToken(): String? = cached

    fun authorizationHeader(): String? = cached?.let { "Bearer $it" }

    /**
     * Header for one export attempt (ENC-1334). Returns the cached
     * header at once when the token is fresh, and also when nobody is
     * signed in (signed-out behavior is unchanged). Only a signed-in
     * user with a missing or expired/imminent token waits, once,
     * for a force-refresh to land before the headers are read. Within
     * the cooldown after a completed forced refresh, exports return
     * the cached header at once instead of forcing another refresh.
     */
    fun authorizationHeaderForExport(): String? {
        if (!needsForcedRefresh()) {
            return authorizationHeader()
        }
        val completedAt = lastForcedRefreshCompletedAtMs
        if (completedAt != null && nowMillis() - completedAt < FORCED_REFRESH_COOLDOWN_MS) {
            return authorizationHeader()
        }
        val pending = forcedRefreshInFlight()
        try {
            runBlocking {
                withTimeoutOrNull(exportRefreshTimeoutMs) { pending.await() }
            }
        } catch (error: CancellationException) {
            // The exporter thread is SDK-owned and pooled; never mutate
            // its interrupt state. Cancellation degrades to the cached
            // header, like a timeout.
            DebugLog.w(
                TAG,
                "Export token refresh join cancelled: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
            )
        } catch (error: Exception) {
            DebugLog.w(
                TAG,
                "Export token refresh join failed: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
            )
        }
        return authorizationHeader()
    }

    private fun needsForcedRefresh(): Boolean {
        if (!hasSignedInUser) {
            return false
        }
        cached ?: return true
        val expiresAt = cachedExpiresAtMs ?: return true
        return expiresAt <= nowMillis() + EXPIRY_SKEW_MS
    }

    private fun forcedRefreshInFlight(): Deferred<Unit> =
        synchronized(refreshLock) {
            val active = inFlightForcedRefresh
            if (active != null && active.isActive) {
                active
            } else {
                scope.async { forceRefresh() }.also { inFlightForcedRefresh = it }
            }
        }

    suspend fun refresh() {
        refreshInternal(force = false)
    }

    /** One forced refresh; on failure the previous token and expiry stay. */
    private suspend fun forceRefresh() {
        refreshInternal(force = true)
    }

    private suspend fun refreshInternal(force: Boolean) {
        val generation = authGeneration
        try {
            val token = if (force) idTokenProvider.freshIdToken() else idTokenProvider.idToken()
            if (token != null) {
                storeToken(token, generation)
            } else {
                DebugLog.w(TAG, "Firebase ID token refresh returned null (keeping existing cached token)")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DebugLog.w(
                TAG,
                "Failed to refresh Firebase ID token: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
            )
        }
        if (force) {
            val completedAt = nowMillis()
            synchronized(refreshLock) {
                if (generation == authGeneration) {
                    lastForcedRefreshCompletedAtMs = completedAt
                }
            }
        }
    }

    private fun storeToken(token: String, generation: Int) {
        val now = nowMillis()
        // Unreadable expiry (non-JWT, malformed, or overflowing exp) is
        // treated as immediately stale; the forced-refresh cooldown
        // bounds any retry loop that this causes.
        val expiresAt = jwtExpiryMillis(token) ?: now
        synchronized(refreshLock) {
            if (generation != authGeneration) {
                return
            }
            cached = token
            cachedExpiresAtMs = expiresAt
            hasSignedInUser = true
        }
    }

    fun start(firebaseAuth: FirebaseAuth) {
        if (listenerRegistered) {
            return
        }
        listenerRegistered = true
        synchronized(refreshLock) {
            currentUserId = firebaseAuth.currentUser?.uid
            hasSignedInUser = currentUserId != null
        }
        // IdTokenListener fires on sign-in, sign-out, and silent hourly ID token
        // rotations; AuthStateListener alone misses rotations, leaving stale JWTs.
        firebaseAuth.addIdTokenListener(
            FirebaseAuth.IdTokenListener { auth ->
                val newUid = auth.currentUser?.uid
                if (newUid == null) {
                    synchronized(refreshLock) {
                        cached = null
                        cachedExpiresAtMs = null
                        hasSignedInUser = false
                        currentUserId = null
                        lastForcedRefreshCompletedAtMs = null
                        authGeneration += 1
                    }
                    DebugLog.w(TAG, "Firebase auth cleared cached ID token (signed out)")
                } else {
                    synchronized(refreshLock) {
                        if (newUid != currentUserId) {
                            currentUserId = newUid
                            lastForcedRefreshCompletedAtMs = null
                            authGeneration += 1
                        }
                        hasSignedInUser = true
                    }
                    scope.launch { refresh() }
                }
            },
        )
        if (hasSignedInUser) {
            scope.launch { refresh() }
        }
    }

    companion object {
        private const val TAG = "FirebaseIdTokenCache"

        // Bounded join on the exporter thread; the refresh itself runs
        // on this cache's IO scope, never on the exporter thread.
        private const val DEFAULT_EXPORT_REFRESH_TIMEOUT_MS = 10_000L

        // Refresh a token this early so expiry races are rare. A
        // forced-refresh failure can still return the previous token
        // past its expiry.
        private const val EXPIRY_SKEW_MS = 5 * 60_000L

        // After a forced refresh completes, exports return the cached
        // header at once for this long instead of forcing a new one.
        private const val FORCED_REFRESH_COOLDOWN_MS = 60_000L
    }
}

private val EXPIRY_CLAIM = Regex("\"exp\"\\s*:\\s*(\\d+)")

private fun jwtExpiryMillis(token: String): Long? {
    val payload = token.split('.').getOrNull(1) ?: return null
    val padded = payload.padEnd(((payload.length + 3) / 4) * 4, '=')
    val decoded =
        try {
            String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            return null
        }
    val seconds = EXPIRY_CLAIM.find(decoded)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
    return try {
        Math.multiplyExact(seconds, 1000L)
    } catch (_: ArithmeticException) {
        null
    }
}
