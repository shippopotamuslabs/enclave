package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionClass
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionMessage
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single direct emit path for operation outcomes (ENC-1168):
 * builds the outcome, emits it exactly once, and degrades to a
 * local warning when the emit path is broken so an emit failure
 * never breaks the caller's flow. Cancellation rethrows through
 * [suspendRunCatching] and emits nothing. The timestamp is read
 * once per emit; latency derives from the start time against that
 * same clock read. This is the canonical helper for every surface;
 * there is no per-feature copy.
 */
@Singleton
class OperationOutcomeEmitter
    @Inject
    constructor(
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) {
    /**
     * Emits one failure outcome. Failure classification is owned by
     * [errorType] (ENC-1283); free-form error messages are not stored on
     * [OperationOutcome].
     */
    // ENC-1168 (LongParameterList, 7 params): each parameter is a distinct outcome/warning field of the emit contract; grouping rejected: a request holder would reintroduce the deleted indirection.
    @Suppress("LongParameterList")
    suspend fun emitFailure(
        tag: String,
        warningPrefix: String,
        operationName: String,
        errorType: OperationErrorType,
        startedMs: Long? = null,
        correlationId: String? = null,
        timestampMs: Long? = null,
        cause: Throwable? = null,
    ) {
        val isExceptional = errorType.failureClass == FailureClassification.EXCEPTIONAL
        val exceptionClass =
            if (isExceptional && cause != null) {
                cause.javaClass.name.takeIf { it.isNotBlank() }?.let(::TelemetryExceptionClass)
            } else {
                null
            }
        val exceptionMessage =
            if (isExceptional && cause != null) {
                cause.message
                    ?.takeIf { it.isNotBlank() }
                    ?.let(TelemetryPiiScrubber::scrub)
                    ?.take(TelemetryPiiScrubber.MAX_EXCEPTION_MESSAGE_CHARS)
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::TelemetryExceptionMessage)
            } else {
                null
            }
        val outcome =
            buildOutcome(
                kind = OperationOutcomeKind.FAILURE,
                operationName = operationName,
                errorType = errorType,
                startedMs = startedMs,
                correlationId = correlationId,
                timestampMs = timestampMs ?: clock.currentTimeMillis(),
                exceptionClass = exceptionClass,
                exceptionMessage = exceptionMessage,
            )
        emit(outcome, tag, warningPrefix)
    }

    /**
     * Emits one success outcome. Successes carry no failure class or
     * error type.
     */
    suspend fun emitSuccess(
        tag: String,
        warningPrefix: String,
        operationName: String,
        startedMs: Long? = null,
        correlationId: String? = null,
    ) {
        val outcome =
            buildOutcome(
                kind = OperationOutcomeKind.SUCCESS,
                operationName = operationName,
                errorType = null,
                startedMs = startedMs,
                correlationId = correlationId,
            )
        emit(outcome, tag, warningPrefix)
    }

    // ENC-1168 (LongParameterList, 6 params): each parameter is a distinct outcome/warning field of the emit contract; grouping rejected: a request holder would reintroduce the deleted indirection.
    @Suppress("LongParameterList")
    private fun buildOutcome(
        kind: OperationOutcomeKind,
        operationName: String,
        errorType: OperationErrorType?,
        startedMs: Long?,
        correlationId: String?,
        timestampMs: Long = clock.currentTimeMillis(),
        exceptionClass: TelemetryExceptionClass? = null,
        exceptionMessage: TelemetryExceptionMessage? = null,
    ): OperationOutcome =
        OperationOutcome(
            eventId = TelemetryEventId(UUID.randomUUID().toString()),
            timestampMs = timestampMs,
            operationName = OperationName(operationName),
            outcome = kind,
            errorType = errorType,
            latencyMs = startedMs?.let { (timestampMs - it).coerceAtLeast(0L) },
            correlationId = correlationId?.let(::CorrelationId),
            exceptionClass = exceptionClass,
            exceptionMessage = exceptionMessage,
        )

    private suspend fun emit(
        outcome: OperationOutcome,
        tag: String,
        warningPrefix: String,
    ) {
        val failure =
            suspendRunCatching {
                telemetry.emit(outcome)
            }.exceptionOrNull()
        if (failure != null) {
            DebugLog.w(tag, "$warningPrefix: ${failure::class.simpleName}")
        }
    }
}
