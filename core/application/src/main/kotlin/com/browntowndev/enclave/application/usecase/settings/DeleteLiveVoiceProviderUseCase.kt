package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import javax.inject.Inject

open class DeleteLiveVoiceProviderUseCase
    @Inject
    constructor(
        private val repository: LiveVoiceProviderPort,
    ) {
        open suspend operator fun invoke(id: LiveVoiceProviderId) {
            repository.deleteLiveVoiceProvider(id)
        }
    }
