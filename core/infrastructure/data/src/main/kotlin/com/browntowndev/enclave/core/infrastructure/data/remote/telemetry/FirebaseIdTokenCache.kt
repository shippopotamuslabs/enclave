package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Singleton

/**
 * Cached Firebase ID token for export-time auth headers (ENC-313).
 *
 * The OpenTelemetry header supplier runs on exporter threads and must be
 * non-blocking, so it reads this cache. The cache refreshes on auth-state
 * changes and whenever the telemetry emitter is about to emit a batch.
 * Refresh failures keep the previous token (exports retry via the SDK's
 * disk buffering); sign-out clears the cache immediately.
 */
@Singleton
class FirebaseIdTokenCache(
    private val idTokenProvider: FirebaseIdTokenProvider,
    @InternalTelemetryLogging private val loggingPort: LocalLoggingPort,
) {
    @Volatile
    private var cached: String? = null

    // ENC-780: singleton token cache owns its refresh scope for its lifetime.
    @Suppress("ForbiddenProductionRunBlockingAndRawScope")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var listenerRegistered = false

    fun cachedToken(): String? = cached

    fun authorizationHeader(): String? = cached?.let { "Bearer $it" }

    suspend fun refresh() {
        cached =
            try {
                idTokenProvider.idToken()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loggingPort.warning(
                    TAG,
                    "Failed to refresh Firebase ID token: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
                cached
            }
    }

    fun start(firebaseAuth: FirebaseAuth) {
        if (listenerRegistered) {
            return
        }
        listenerRegistered = true
        firebaseAuth.addAuthStateListener { auth ->
            if (auth.currentUser == null) {
                cached = null
            } else {
                scope.launch { refresh() }
            }
        }
        if (firebaseAuth.currentUser != null) {
            scope.launch { refresh() }
        }
    }

    companion object {
        private const val TAG = "FirebaseIdTokenCache"
    }
}
