package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity

interface TelemetryOtlpClient {
    suspend fun uploadBatch(events: List<TelemetryEventEntity>): Result<Unit>

    suspend fun recordOutboxDropped(
        count: Int,
        reason: OutboxDropReason,
        refreshToken: Boolean,
    ): Result<Unit>
}
