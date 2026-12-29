package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import java.util.UUID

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

/**
 * Emits a bounded failure [OperationOutcome] while propagating
 * [CancellationException] and guarding secondary failures in [onFailure]
 * (ENC-1288).
 */
// ENC-1288 (LongParameterList, 6 params): cohesive bounded-outcome parameters for shared emit helper.
@Suppress("LongParameterList")
suspend fun Telemetry.emitFailureOutcomeSafely(
    operationName: String,
    errorType: OperationErrorType,
    isTerminal: Boolean,
    timestampMs: Long,
    correlationId: CorrelationId? = null,
    onFailure: (Throwable) -> Unit,
) {
    suspendRunCatching {
        emit(
            OperationOutcome(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = timestampMs,
                operationName = OperationName(operationName),
                outcome = OperationOutcomeKind.FAILURE,
                errorType = errorType,
                isTerminal = isTerminal,
                correlationId = correlationId,
            ),
        )
    }.onFailure { emitFailure ->
        try {
            onFailure(emitFailure)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Secondary reporting failure: emit already failed; swallow.
        }
    }
}
