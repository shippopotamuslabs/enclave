package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort

/** Recording [EmbeddingRegenerationEnqueuePort] fake (ENC-28). */
class FakeEmbeddingRegenerationEnqueuePort : EmbeddingRegenerationEnqueuePort {
    var enqueueCount = 0
    var resumeCount = 0
    var resumeFailure: Throwable? = null

    override fun enqueueFullRegeneration() {
        enqueueCount++
    }

    override suspend fun resumePendingIfNeeded() {
        resumeCount++
        resumeFailure?.let { throw it }
    }
}
