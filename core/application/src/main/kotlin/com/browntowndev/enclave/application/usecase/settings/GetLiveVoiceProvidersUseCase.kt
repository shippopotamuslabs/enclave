package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

open class GetLiveVoiceProvidersUseCase
    @Inject
    constructor(
        private val repository: LiveVoiceProviderPort,
    ) {
        open operator fun invoke(): Flow<List<LiveVoiceProviderAsset>> = repository.getLiveVoiceProviders()
    }
