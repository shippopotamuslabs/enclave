package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacArtifactIngestSchedulerPort

/** Recording [CacArtifactIngestSchedulerPort] fake (ENC-1091). */
class FakeCacArtifactIngestSchedulerPort : CacArtifactIngestSchedulerPort {
    val enqueued = mutableListOf<Pair<String, String?>>()

    override fun enqueue(
        sessionId: String,
        chatId: String?,
    ) {
        enqueued += sessionId to chatId
    }
}
