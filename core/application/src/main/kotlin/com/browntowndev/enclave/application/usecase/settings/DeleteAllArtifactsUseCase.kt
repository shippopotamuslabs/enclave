package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.CleanupRepository
import javax.inject.Inject

/** Deletes persisted artifacts/documents via [cleanupRepository]. */
open class DeleteAllArtifactsUseCase
    @Inject
    constructor(
        private val cleanupRepository: CleanupRepository,
    ) {
        open suspend operator fun invoke() {
            cleanupRepository.deleteAllArtifacts()
        }
    }
