package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity

/**
 * Emits a batch of Room-outbox telemetry events through the OpenTelemetry
 * SDK (ENC-313). The outbox and WorkManager scheduling remain the app's
 * buffering/delivery layer; this replaces the hand-rolled OTLP JSON
 * encoder and OkHttp transport.
 */
interface TelemetryOtelEmitter {
    suspend fun emitBatch(events: List<TelemetryEventEntity>): Result<Unit>

    suspend fun recordOutboxDropped(
        count: Int,
        reason: OutboxDropReason,
        refreshToken: Boolean,
    ): Result<Unit>
}
