package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import javax.inject.Inject
import javax.inject.Singleton

/** [EmbeddingRegenerationEnqueuePort] adapter over the batch coordinator (ENC-521). */
@Singleton
class EmbeddingRegenerationEnqueueAdapter
    @Inject
    constructor(
        private val coordinator: EmbeddingRegenerationCoordinator,
    ) : EmbeddingRegenerationEnqueuePort {
        override fun enqueueFullRegeneration() {
            coordinator.enqueueFullRegeneration()
        }

        override suspend fun resumePendingIfNeeded() {
            coordinator.resumeIfPending()
        }
    }
