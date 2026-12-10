package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Suspends tainted outbound tool execution until the user approves or declines via the active UI.
 */
@Singleton
class OutboundToolConfirmationCoordinator
    @Inject
    constructor() : OutboundToolConfirmationPort {
        private val requestMutex = Mutex()
        private val decisionLock = Any()
        private var pendingDecision: Pair<String, CompletableDeferred<Boolean>>? = null

        private val _pendingRequest = MutableStateFlow<OutboundToolConfirmationRequest?>(null)
        override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> = _pendingRequest.asStateFlow()

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean =
            requestMutex.withLock {
                val requestId = UUID.randomUUID().toString()
                val deferred = CompletableDeferred<Boolean>()
                synchronized(decisionLock) {
                    pendingDecision = requestId to deferred
                }
                val request =
                    OutboundToolConfirmationRequest(
                        requestId = requestId,
                        chatId = chatId,
                        toolName = toolName,
                    )
                _pendingRequest.value = request
                try {
                    deferred.await()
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
            approved: Boolean,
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
            deferred?.complete(approved)
        }
    }
