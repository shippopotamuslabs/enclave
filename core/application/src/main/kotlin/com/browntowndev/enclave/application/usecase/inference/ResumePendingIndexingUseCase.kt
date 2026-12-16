package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import javax.inject.Inject

/**
 * Resumes any durable pending on-device embedding indexing work on app launch or vault unlock.
 */
class ResumePendingIndexingUseCase
    @Inject
    constructor(
        private val embeddingRegenerationEnqueuePort: EmbeddingRegenerationEnqueuePort,
    ) {
        suspend operator fun invoke() = embeddingRegenerationEnqueuePort.resumePendingIfNeeded()
    }
