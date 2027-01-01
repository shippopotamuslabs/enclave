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
 * Bounded operation name for cloud steer feed outcomes (ENC-1282).
 * Shared by `:core:infrastructure:agent` and `:core:infrastructure:inference`.
 */
const val CLOUD_STEER_FEED_OPERATION: String = "cloud.steer.feed"

/**
 * Emits a bounded failure [OperationOutcome] while propagating
 * [CancellationException] and guarding secondary failures in [onFailure]
 * (ENC-1288).
 */
// ENC-1432 (LongParameterList): shared emit helper: parameters are the bounded outcome fields every emit site observes
@Suppress("LongParameterList")
suspend fun Telemetry.emitFailureOutcomeSafely(
    operationName: String,
    errorType: OperationErrorType,
    isTerminal: Boolean,
    timestampMs: Long,
    correlationId: CorrelationId? = null,
    onFailure: (Throwable) -> Unit,
) {
    emitOperationOutcomeSafely(
        operationName = operationName,
        outcome = OperationOutcomeKind.FAILURE,
        errorType = errorType,
        isTerminal = isTerminal,
        timestampMs = timestampMs,
        correlationId = correlationId,
        onFailure = onFailure,
    )
}

/**
 * Emits a bounded success [OperationOutcome] so ratio-based failure alerts
 * retain a denominator, while propagating [CancellationException] and guarding
 * secondary failures in [onFailure] (ENC-1282).
 */
suspend fun Telemetry.emitSuccessOutcomeSafely(
    operationName: String,
    isTerminal: Boolean,
    timestampMs: Long,
    correlationId: CorrelationId? = null,
    onFailure: (Throwable) -> Unit,
) {
    emitOperationOutcomeSafely(
        operationName = operationName,
        outcome = OperationOutcomeKind.SUCCESS,
        errorType = null,
        isTerminal = isTerminal,
        timestampMs = timestampMs,
        correlationId = correlationId,
        onFailure = onFailure,
    )
}

// ENC-1432 (LongParameterList): shared emit helper: parameters are the bounded outcome fields every emit site observes
@Suppress("LongParameterList")
private suspend fun Telemetry.emitOperationOutcomeSafely(
    operationName: String,
    outcome: OperationOutcomeKind,
    errorType: OperationErrorType?,
    isTerminal: Boolean,
    timestampMs: Long,
    correlationId: CorrelationId?,
    onFailure: (Throwable) -> Unit,
) {
    suspendRunCatching {
        emit(
            OperationOutcome(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = timestampMs,
                operationName = OperationName(operationName),
                outcome = outcome,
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

/**
 * Emits a bounded `cloud.steer.feed` discard outcome without attaching a raw
 * domain steer UUID to `correlation.id` (ENC-1282).
 */
suspend fun Telemetry.emitCloudSteerDiscardSafely(
    errorType: OperationErrorType,
    timestampMs: Long,
    onFailure: (Throwable) -> Unit,
) {
    emitFailureOutcomeSafely(
        operationName = CLOUD_STEER_FEED_OPERATION,
        errorType = errorType,
        isTerminal = false,
        timestampMs = timestampMs,
        correlationId = null,
        onFailure = onFailure,
    )
}

/**
 * Emits a bounded non-terminal MODEL_NOT_READY outcome for a degrade that
 * keeps the turn usable without the embedding model (ENC-1474). Callers keep
 * their operation-name constants at the call site.
 */
suspend fun Telemetry.emitModelNotReadyDegradeSafely(
    operationName: String,
    timestampMs: Long,
    onFailure: (Throwable) -> Unit,
) {
    emitFailureOutcomeSafely(
        operationName = operationName,
        errorType = OperationErrorType.MODEL_NOT_READY,
        isTerminal = false,
        timestampMs = timestampMs,
        correlationId = null,
        onFailure = onFailure,
    )
}

/**
 * Emits a bounded `cloud.steer.feed` success outcome so discard-rate alerts
 * have a denominator (ENC-1282).
 */
suspend fun Telemetry.emitCloudSteerSuccessSafely(
    timestampMs: Long,
    onFailure: (Throwable) -> Unit,
) {
    emitSuccessOutcomeSafely(
        operationName = CLOUD_STEER_FEED_OPERATION,
        isTerminal = false,
        timestampMs = timestampMs,
        correlationId = null,
        onFailure = onFailure,
    )
}
