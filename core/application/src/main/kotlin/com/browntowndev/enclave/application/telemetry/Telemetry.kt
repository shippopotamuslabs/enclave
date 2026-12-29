package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan

/**
 * Unified operational telemetry facade (ENC-1283).
 *
 * Intentionally lives outside `application/port/` and does not use the `*Port`
 * suffix so presentation classes may inject it directly alongside use cases
 * without widening port rules. Concrete wiring lands in a subsequent slice.
 */
interface Telemetry {
    suspend fun emit(event: TelemetryEvent)

    suspend fun <T> trace(
        span: TraceSpan,
        block: suspend () -> T,
    ): T
}
