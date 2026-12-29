package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TelemetryOtlpClientImpl
    @Inject
    constructor(
        private val emitter: TelemetryOtelEmitter,
    ) : TelemetryOtlpClient {
        override suspend fun uploadBatch(events: List<TelemetryEventEntity>): Result<Unit> = emitter.emitBatch(events)

        override suspend fun recordOutboxDropped(
            count: Int,
            reason: OutboxDropReason,
            refreshToken: Boolean,
        ): Result<Unit> = emitter.recordOutboxDropped(count, reason, refreshToken)
    }
