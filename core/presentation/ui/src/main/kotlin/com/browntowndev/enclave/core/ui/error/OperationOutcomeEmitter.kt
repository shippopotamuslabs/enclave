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

private data class BuildOutcomeFields(
    val operationName: String,
    val errorType: OperationErrorType?,
    val startedMs: Long?,
    val correlationId: String?,
    val timestampMs: Long,
    val exceptionClass: TelemetryExceptionClass? = null,
    val exceptionMessage: TelemetryExceptionMessage? = null,
)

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
    // ENC-1435 (LongParameterList): public emit contract; each param is a distinct outcome/warning field and callers span chat/settings modules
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
                fields =
                    BuildOutcomeFields(
                        operationName = operationName,
                        errorType = errorType,
                        startedMs = startedMs,
                        correlationId = correlationId,
                        timestampMs = timestampMs ?: clock.currentTimeMillis(),
                        exceptionClass = exceptionClass,
                        exceptionMessage = exceptionMessage,
                    ),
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
                fields =
                    BuildOutcomeFields(
                        operationName = operationName,
                        errorType = null,
                        startedMs = startedMs,
                        correlationId = correlationId,
                        timestampMs = clock.currentTimeMillis(),
                    ),
            )
        emit(outcome, tag, warningPrefix)
    }

    private fun buildOutcome(
        kind: OperationOutcomeKind,
        fields: BuildOutcomeFields,
    ): OperationOutcome =
        OperationOutcome(
            eventId = TelemetryEventId(UUID.randomUUID().toString()),
            timestampMs = fields.timestampMs,
            operationName = OperationName(fields.operationName),
            outcome = kind,
            errorType = fields.errorType,
            latencyMs = fields.startedMs?.let { (fields.timestampMs - it).coerceAtLeast(0L) },
            correlationId = fields.correlationId?.let(::CorrelationId),
            exceptionClass = fields.exceptionClass,
            exceptionMessage = fields.exceptionMessage,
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
