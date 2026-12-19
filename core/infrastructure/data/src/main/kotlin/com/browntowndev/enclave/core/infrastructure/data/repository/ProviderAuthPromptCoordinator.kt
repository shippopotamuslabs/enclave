package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptPort
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Suspends a provider-gated agent action until the user completes sign-in, cancels,
 * dismisses, or hits the timeout. In-memory only so app restart never leaves stuck state.
 */
@Singleton
class ProviderAuthPromptCoordinator(
    private val timeoutMillis: Long,
) : ProviderAuthPromptPort {
    @Inject
    constructor() : this(DEFAULT_AUTH_TIMEOUT_MS)

    private val requestMutex = Mutex()
    private val decisionLock = Any()
    private var pendingDecision: Pair<String, CompletableDeferred<Boolean>>? = null

    private val _pendingRequest = MutableStateFlow<ProviderAuthPromptRequest?>(null)
    override val pendingRequest: StateFlow<ProviderAuthPromptRequest?> = _pendingRequest.asStateFlow()

    override suspend fun requestAuth(
        chatId: ChatId?,
        provider: AuthProvider,
        reason: String?,
    ): Boolean =
        requestMutex.withLock {
            val requestId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<Boolean>()
            synchronized(decisionLock) {
                pendingDecision = requestId to deferred
            }
            _pendingRequest.value =
                ProviderAuthPromptRequest(
                    requestId = requestId,
                    chatId = chatId,
                    provider = provider,
                    reason = reason,
                )
            try {
                withTimeoutOrNull(timeoutMillis) { deferred.await() } ?: false
            } finally {
                synchronized(decisionLock) {
                    if (pendingDecision?.first == requestId) {
                        pendingDecision = null
                    }
                }
                if (_pendingRequest.value?.requestId == requestId) {
                    _pendingRequest.value = null
                }
            }
        }

    override fun resolve(
        requestId: String,
        connected: Boolean,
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
        if (_pendingRequest.value?.requestId == requestId) {
            _pendingRequest.value = null
        }
        deferred?.complete(connected)
    }

    private companion object {
        const val DEFAULT_AUTH_TIMEOUT_MS = 300_000L
    }
}
