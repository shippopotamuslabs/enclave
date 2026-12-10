package com.browntowndev.enclave.application.port.telemetry

/**
 * Uploads pending telemetry events held by infrastructure storage
 * (ENC-262). Implementations own batching/ack semantics; callers only
 * learn success vs retryable failure.
 */
interface TelemetryUploadPort {
    suspend fun uploadPending(): Result<Unit>
}
