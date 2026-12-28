package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan

/**
 * Shared no-op [Telemetry] mirroring the no-op logging port for optional test defaults
 * where no production telemetry sink is supplied (ENC-1288).
 */
internal object NoOpTelemetry : Telemetry {
    override suspend fun emit(event: TelemetryEvent) = Unit

    override suspend fun <T> trace(
        span: TraceSpan,
        block: suspend () -> T,
    ): T = block()
}
