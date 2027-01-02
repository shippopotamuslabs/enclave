package com.browntowndev.enclave.domain.model.cac

/**
 * Options for creating a CAC session (`session.create`, ENC-1493). Every
 * field is optional; null omits the wire parameter so the daemon applies
 * its configured defaults. An explicit [checkpointId] restores a saved
 * session checkpoint instead of starting fresh.
 */
data class CacCreateSessionRequest(
    val environment: String? = null,
    val project: String? = null,
    val branch: String? = null,
    val checkpointId: String? = null,
)
