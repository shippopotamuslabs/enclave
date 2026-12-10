package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderRepositoryPort
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

open class GetLiveVoiceProvidersUseCase
    @Inject
    constructor(
        private val repository: LiveVoiceProviderRepositoryPort,
    ) {
        open operator fun invoke(): Flow<List<LiveVoiceProviderAsset>> = repository.getLiveVoiceProviders()
    }
