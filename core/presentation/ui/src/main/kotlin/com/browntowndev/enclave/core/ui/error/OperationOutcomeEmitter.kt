package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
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
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
        private val loggingPort: LoggingPort,
    ) {
    /**
     * Emits one failure outcome. [failureClass] is the caller's
     * judgement (expected for routine business outcomes); [errorType]
     * and [errorMessage] carry the bounded failure detail.
     */
    // ENC-1168 (LongParameterList, 9 params): each parameter is a distinct outcome/warning field of the emit contract; grouping rejected: a request holder would reintroduce the deleted indirection.
    @Suppress("LongParameterList")
    suspend fun emitFailure(
        tag: String,
        warningPrefix: String,
        operationName: String,
        failureClass: FailureClassification,
        errorType: OperationErrorType,
        errorMessage: String?,
        startedMs: Long? = null,
        correlationId: String? = null,
        timestampMs: Long? = null,
    ) {
        val outcome =
            buildOutcome(
                kind = OperationOutcomeKind.FAILURE,
                operationName = operationName,
                failureClass = failureClass,
                errorType = errorType,
                errorMessage = errorMessage,
                startedMs = startedMs,
                correlationId = correlationId,
                timestampMs = timestampMs ?: clock.currentTimeMillis(),
            )
        emit(outcome, tag, warningPrefix)
    }

    /**
     * Emits one success outcome. Successes carry no failure class or
     * error type but may carry bounded detail in [detailMessage]
     * (e.g. a migration marker), stored in the outcome's
     * error-message field.
     */
    // ENC-1168 (LongParameterList, 6 params): each parameter is a distinct outcome/warning field of the emit contract, including detailMessage for bounded success detail; grouping rejected: a request holder would reintroduce the deleted indirection.
    @Suppress("LongParameterList")
    suspend fun emitSuccess(
        tag: String,
        warningPrefix: String,
        operationName: String,
        startedMs: Long? = null,
        correlationId: String? = null,
        detailMessage: String? = null,
    ) {
        val outcome =
            buildOutcome(
                kind = OperationOutcomeKind.SUCCESS,
                operationName = operationName,
                failureClass = null,
                errorType = null,
                errorMessage = detailMessage,
                startedMs = startedMs,
                correlationId = correlationId,
            )
        emit(outcome, tag, warningPrefix)
    }

    // ENC-1168 (LongParameterList, 8 params): each parameter is a distinct outcome/warning field of the emit contract; grouping rejected: a request holder would reintroduce the deleted indirection.
    @Suppress("LongParameterList")
    private fun buildOutcome(
        kind: OperationOutcomeKind,
        operationName: String,
        failureClass: FailureClassification?,
        errorType: OperationErrorType?,
        errorMessage: String?,
        startedMs: Long?,
        correlationId: String?,
        timestampMs: Long = clock.currentTimeMillis(),
    ): OperationOutcome =
        OperationOutcome(
            eventId = UUID.randomUUID().toString(),
            timestampMs = timestampMs,
            operationName = operationName,
            outcome = kind,
            failureClass = failureClass,
            errorType = errorType,
            errorMessage = errorMessage,
            latencyMs = startedMs?.let { (timestampMs - it).coerceAtLeast(0L) },
            correlationId = correlationId,
        )

    private suspend fun emit(
        outcome: OperationOutcome,
        tag: String,
        warningPrefix: String,
    ) {
        val failure =
            suspendRunCatching {
                emitOperationOutcomeUseCase(outcome)
            }.exceptionOrNull()
        if (failure != null) {
            loggingPort.warning(tag, "$warningPrefix: ${failure::class.simpleName}")
        }
    }
}
