package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

class ObserveOutboundToolConfirmationUseCase
    @Inject
    constructor(
        private val port: OutboundToolConfirmationPort,
    ) {
        operator fun invoke(): StateFlow<OutboundToolConfirmationRequest?> = port.pendingRequest
    }

class ResolveOutboundToolConfirmationUseCase
    @Inject
    constructor(
        private val port: OutboundToolConfirmationPort,
    ) {
        operator fun invoke(
            requestId: String,
            approved: Boolean,
        ) = port.resolve(requestId, approved)
    }

class RequestOutboundToolConfirmationUseCase
    @Inject
    constructor(
        private val port: OutboundToolConfirmationPort,
    ) {
        suspend operator fun invoke(
            chatId: ChatId?,
            toolName: String,
        ): Boolean = port.requestConfirmation(chatId, toolName)
    }

class RegisterAllowedExtractUrlsUseCase
    @Inject
    constructor(
        private val store: AllowedExtractUrlStorePort,
    ) {
        operator fun invoke(
            chatId: ChatId?,
            text: String,
        ) = store.registerUrlsFromText(chatId, text)
    }
