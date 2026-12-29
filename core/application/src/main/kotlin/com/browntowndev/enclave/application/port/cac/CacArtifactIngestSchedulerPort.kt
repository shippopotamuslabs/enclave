package com.browntowndev.enclave.application.port.cac

/**
 * Schedules a CAC artifact pull (ENC-1091): enqueued when a session
 * terminates, and the WorkManager job is the recovery backstop that
 * completes the pull if the process died mid-transfer.
 */
interface CacArtifactIngestSchedulerPort {
    fun enqueue(
        sessionId: String,
        chatId: String?,
        originMessageId: String? = null,
    )
}
