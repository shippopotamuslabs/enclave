package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacArtifactIngestSchedulerPort

/** Recording [CacArtifactIngestSchedulerPort] fake (ENC-1091). */
class FakeCacArtifactIngestSchedulerPort : CacArtifactIngestSchedulerPort {
    val enqueued = mutableListOf<Triple<String, String?, String?>>()

    override fun enqueue(
        sessionId: String,
        chatId: String?,
        originMessageId: String?,
    ) {
        enqueued += Triple(sessionId, chatId, originMessageId)
    }
}
