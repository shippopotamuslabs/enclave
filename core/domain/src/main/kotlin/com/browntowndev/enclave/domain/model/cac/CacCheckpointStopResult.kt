package com.browntowndev.enclave.domain.model.cac

/**
 * Outcome returned by daemon `session.stop` (`checkpointStopSession`,
 * CAC-117 / ENC-1492). Both fields are null when the daemon stopped a
 * session without capturing a checkpoint (e.g. provisioning abort or already gone).
 */
data class CacCheckpointStopResult(
    val checkpointId: String? = null,
    val expiresAt: String? = null,
)
