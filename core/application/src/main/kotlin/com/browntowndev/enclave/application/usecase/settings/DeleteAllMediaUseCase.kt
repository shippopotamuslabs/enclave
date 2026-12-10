package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.StudioRepositoryPort
import javax.inject.Inject

/** Deletes every studio media asset via [studioRepository]. */
open class DeleteAllMediaUseCase
    @Inject
    constructor(
        private val studioRepository: StudioRepositoryPort,
    ) {
        open suspend operator fun invoke() {
            studioRepository.deleteAllMedia()
        }
    }
