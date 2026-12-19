package com.browntowndev.enclave.core.infrastructure.data.repository

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared serialized suspended-prompt coordinator used by outbound tool confirmation
 * and provider auth sign-in cards. In-memory only so app restart never leaves stuck state.
 *
 * When [timeoutMillis] is null, waits indefinitely until [resolve] or coroutine cancellation.
 */
internal class SuspendedPromptCoordinator<R : Any>(
    private val requestIdOf: (R) -> String,
    private val timeoutMillis: Long? = null,
) {
    private val requestMutex = Mutex()
    private val decisionLock = Any()
    private var pendingDecision: Pair<String, CompletableDeferred<Boolean>>? = null

    private val _pendingRequest = MutableStateFlow<R?>(null)
    val pendingRequest: StateFlow<R?> = _pendingRequest.asStateFlow()

    suspend fun request(createRequest: (requestId: String) -> R): Boolean =
        requestMutex.withLock {
            val requestId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<Boolean>()
            synchronized(decisionLock) {
                pendingDecision = requestId to deferred
            }
            _pendingRequest.value = createRequest(requestId)
            try {
                if (timeoutMillis != null) {
                    withTimeoutOrNull(timeoutMillis) { deferred.await() } ?: false
                } else {
                    deferred.await()
                }
            } finally {
                synchronized(decisionLock) {
                    if (pendingDecision?.first == requestId) {
                        pendingDecision = null
                    }
                }
                if (_pendingRequest.value?.let(requestIdOf) == requestId) {
                    _pendingRequest.value = null
                }
            }
        }

    fun resolve(
        requestId: String,
        accepted: Boolean,
    ) {
        val deferred =
            synchronized(decisionLock) {
                val current = pendingDecision
                if (current != null && current.first == requestId) {
                    pendingDecision = null
                    current.second
                } else {
                    null
                }
            }
        if (_pendingRequest.value?.let(requestIdOf) == requestId) {
            _pendingRequest.value = null
        }
        deferred?.complete(accepted)
    }
}
