package com.browntowndev.enclave.application.port.inference

/**
 * Enqueues a full embedding regeneration scan (ENC-521) or resumes persisted
 * pending indexing on launch/post-sync. The infrastructure adapter owns batch-queue
 * mechanics; application use cases trigger regeneration without touching the queue directly.
 */
interface EmbeddingRegenerationEnqueuePort {
    fun enqueueFullRegeneration()

    suspend fun resumePendingIfNeeded()
}
