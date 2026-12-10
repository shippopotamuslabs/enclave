package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.application.port.repository.MediaProviderRepositoryPort
import javax.inject.Inject

/**
 * Use case for deleting a media provider configuration.
 */
open class DeleteMediaProviderUseCase
    @Inject
    constructor(
        private val mediaProviderRepository: MediaProviderRepositoryPort,
    ) {
        open suspend operator fun invoke(id: MediaProviderId) {
            mediaProviderRepository.deleteMediaProvider(id)
        }
    }
