package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.CleanupPort
import javax.inject.Inject

/** Deletes persisted artifacts/documents via [cleanupRepository]. */
open class DeleteAllArtifactsUseCase
    @Inject
    constructor(
        private val cleanupRepository: CleanupPort,
    ) {
        open suspend operator fun invoke() {
            cleanupRepository.deleteAllArtifacts()
        }
    }
