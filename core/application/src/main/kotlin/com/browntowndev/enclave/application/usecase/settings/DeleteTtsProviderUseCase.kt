package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.application.port.repository.TtsProviderPort
import javax.inject.Inject

open class DeleteTtsProviderUseCase
    @Inject
    constructor(
        private val repository: TtsProviderPort,
    ) {
        open suspend operator fun invoke(id: TtsProviderId) {
            repository.deleteTtsProvider(id)
        }
    }
