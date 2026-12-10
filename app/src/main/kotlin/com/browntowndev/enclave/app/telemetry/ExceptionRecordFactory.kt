package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.domain.model.telemetry.ExceptionRecord
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import java.util.UUID

internal object ExceptionRecordFactory {
    // ENC-315 provenance: the former detailedTrackingEnabled=false redacted
    // branch had no production caller (the tracking gate already suppresses
    // emission upstream), so the dead degraded path is removed rather than
    // left as a silent alternative. Scrubbing still happens at persistence
    // (TelemetryPayloadRedactor) and at the log adapters.
    fun create(
        tag: String,
        message: String,
        throwable: Throwable,
        classification: FailureClassification = FailureClassification.EXCEPTIONAL,
    ): ExceptionRecord =
        ExceptionRecord(
            eventId = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            tag = tag,
            message = message,
            throwableType = throwable::class.java.name,
            stackTrace = throwable.stackTraceToString(),
            severity = TelemetrySeverity.ERROR,
            classification = classification,
        )
}
