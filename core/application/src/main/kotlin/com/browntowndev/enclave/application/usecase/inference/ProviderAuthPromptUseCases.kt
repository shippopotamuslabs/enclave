package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptPort
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptRequest
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

class ObserveProviderAuthPromptUseCase
    @Inject
    constructor(
        private val port: ProviderAuthPromptPort,
    ) {
        operator fun invoke(): StateFlow<ProviderAuthPromptRequest?> = port.pendingRequest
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
