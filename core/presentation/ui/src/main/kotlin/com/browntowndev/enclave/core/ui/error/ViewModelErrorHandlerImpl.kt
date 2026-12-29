package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ViewModelErrorHandler"
private const val GENERIC_USER_MESSAGE = "An unexpected error occurred"

@Singleton
class ViewModelErrorHandlerImpl
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val crashBoundary: CrashBoundary,
        private val clock: Clock,
        private val operationOutcomeEmitter: OperationOutcomeEmitter,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
    ) : ViewModelErrorHandler {
        private val _errorEvents = Channel<String>(Channel.BUFFERED)
        override val errorEvents: Flow<String> = _errorEvents.receiveAsFlow()

        private var lastErrorTime = -5000L
        private val DEBOUNCE_MILLIS = 5000L

        override fun handleError(request: ViewModelErrorRequest) {
            val cause = request.cause
            if (cause is CancellationException) return

            val correlationId = CorrelationIdGenerator.generate()
            val devMessage = request.devMessage ?: cause?.message

            // 1. Record exactly once at this boundary, in the failure's class:
            // exceptional failures go to the crash sink (the single home for
            // exceptional records, ENC-672); expected failures stay local
            // operational signal plus an operation outcome (ENC-841). Both
            // classes also emit the outcome: exceptional outcomes ride its
            // sanctioned bare counter, never an exception record.
            when (request.classification) {
                FailureClassification.EXCEPTIONAL -> {
                    val recorded = cause ?: missingCauseMarker(request, devMessage)
                    val exceptionalReason =
                        if (request.errorType?.failureClass == FailureClassification.EXCEPTIONAL) {
                            request.errorType
                        } else {
                            OperationErrorType.UNEXPECTED_FAILURE
                        }
                    crashBoundary.recordUnexpected(
                        UnexpectedFailure(
                            site = BoundarySite.VIEW_MODEL,
                            operation = OperationName(request.operationName),
                            reason = exceptionalReason,
                            throwable = recorded,
                            correlationId = CorrelationId(correlationId),
                        ),
                    )
                }
                FailureClassification.EXPECTED -> {
                    val message = devMessage ?: request.operationName
                    if (cause != null) {
                        loggingPort.warning(request.operationName, message, cause)
                    } else {
                        loggingPort.warning(request.operationName, message)
                    }
                }
            }
            emitOutcome(request, correlationId)

            // 2. Debounce and emit user-facing message. Recording above is
            // never debounced; only the UI event is. Exceptional failures
            // always show the safe generic copy; expected failures show the
            // caller's copy (or the generic when blank), suffixed with the
            // correlation reference stamped on the outcome.
            val currentTime = clock.currentTimeMillis()
            if (currentTime - lastErrorTime >= DEBOUNCE_MILLIS) {
                lastErrorTime = currentTime
                val base =
                    when (request.classification) {
                        FailureClassification.EXCEPTIONAL -> GENERIC_USER_MESSAGE
                        FailureClassification.EXPECTED -> request.userMessage.ifBlank { GENERIC_USER_MESSAGE }
                    }
                _errorEvents.trySend("$base (Ref: $correlationId)")
            }
        }

        /**
         * Exceptional-without-cause is a caller bug; synthesizing a marked
         * throwable keeps the failure recorded instead of silently dropped.
         */
        private fun missingCauseMarker(
            request: ViewModelErrorRequest,
            devMessage: String?,
        ): Throwable = IllegalStateException("Missing cause for exceptional failure: ${devMessage ?: request.operationName}")

        private fun emitOutcome(
            request: ViewModelErrorRequest,
            correlationId: String,
        ) {
            val handledAtMs = clock.currentTimeMillis()
            val resolvedErrorType =
                when (request.classification) {
                    FailureClassification.EXCEPTIONAL ->
                        if (request.errorType?.failureClass == FailureClassification.EXCEPTIONAL) {
                            request.errorType
                        } else {
                            OperationErrorType.UNEXPECTED_FAILURE
                        }
                    FailureClassification.EXPECTED ->
                        if (request.errorType?.failureClass == FailureClassification.EXPECTED) {
                            request.errorType
                        } else {
                            OperationErrorType.VALIDATION_FAILED
                        }
                }
            try {
                applicationScope.launch {
                    operationOutcomeEmitter.emitFailure(
                        tag = TAG,
                        warningPrefix = "Failed to emit operation outcome telemetry",
                        operationName = request.operationName,
                        errorType = resolvedErrorType,
                        correlationId = correlationId,
                        timestampMs = handledAtMs,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loggingPort.warning(TAG, "Failed to launch operation outcome emission: ${e::class.simpleName}")
            }
        }
    }
