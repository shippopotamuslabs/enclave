package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptPort
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

class ObserveProviderAuthPromptUseCase
    @Inject
    constructor(
        private val port: ProviderAuthPromptPort,
    ) {
        operator fun invoke(): StateFlow<ProviderAuthPromptRequest?> = port.pendingRequest
    }

class RequestProviderAuthPromptUseCase
    @Inject
    constructor(
        private val port: ProviderAuthPromptPort,
    ) {
        suspend operator fun invoke(
            chatId: ChatId?,
            provider: AuthProvider,
            reason: String? = null,
        ): Boolean = port.requestAuth(chatId, provider, reason)
    }

class ResolveProviderAuthPromptUseCase
    @Inject
    constructor(
        private val port: ProviderAuthPromptPort,
    ) {
        operator fun invoke(
            requestId: String,
            connected: Boolean,
        ) = port.resolve(requestId, connected)
    }
