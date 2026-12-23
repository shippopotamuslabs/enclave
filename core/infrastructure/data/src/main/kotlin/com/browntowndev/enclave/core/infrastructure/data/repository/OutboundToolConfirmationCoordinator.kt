package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Suspends tainted outbound tool execution until the user approves or declines via the active UI.
 */
@Singleton
class OutboundToolConfirmationCoordinator
    @Inject
    constructor() : OutboundToolConfirmationPort {
        private val delegate =
            SuspendedPromptCoordinator<OutboundToolConfirmationRequest>(
                requestIdOf = OutboundToolConfirmationRequest::requestId,
                timeoutMillis = null,
            )

        override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> = delegate.pendingRequest

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean =
            delegate.request { requestId ->
                OutboundToolConfirmationRequest(
                    requestId = requestId,
                    chatId = chatId,
                    toolName = toolName,
                )
            }

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) = delegate.resolve(requestId, approved)
    }
