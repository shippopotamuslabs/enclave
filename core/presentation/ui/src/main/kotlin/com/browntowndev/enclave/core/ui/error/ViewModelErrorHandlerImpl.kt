package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ViewModelErrorHandler"
private const val GENERIC_USER_MESSAGE = "An unexpected error occurred"

@Singleton
class ViewModelErrorHandlerImpl
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val clock: Clock,
        private val telemetryEventPort: TelemetryEventPort,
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
                    loggingPort.recordExceptionalFailure(
                        request.operationName,
                        devMessage ?: recorded.message ?: request.operationName,
                        recorded,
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
            emitOutcome(request, devMessage, correlationId)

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

        override fun coroutineExceptionHandler(
            operationName: String,
            devMessage: String,
            userMessage: String,
            classification: FailureClassification,
            errorType: OperationErrorType?,
        ): CoroutineExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                handleError(
                    ViewModelErrorRequest(
                        operationName = operationName,
                        classification = classification,
                        userMessage = userMessage,
                        cause = throwable,
                        errorType = errorType,
                        devMessage = devMessage,
                    ),
                )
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
            devMessage: String?,
            correlationId: String,
        ) {
            val outcome =
                OperationOutcome(
                    eventId = UUID.randomUUID().toString(),
                    timestampMs = clock.currentTimeMillis(),
                    operationName = request.operationName,
                    outcome = OperationOutcomeKind.FAILURE,
                    failureClass = request.classification,
                    errorType = request.errorType ?: OperationErrorType.UNKNOWN,
                    errorMessage = devMessage,
                    correlationId = correlationId,
                )
            try {
                applicationScope.launch {
                    try {
                        telemetryEventPort.emitOperationOutcome(outcome)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        loggingPort.warning(
                            TAG,
                            "Failed to emit operation outcome telemetry: ${TelemetryPiiScrubber.scrub(t.message).orEmpty()}",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                loggingPort.warning(
                    TAG,
                    "Failed to emit operation outcome telemetry: ${TelemetryPiiScrubber.scrub(t.message).orEmpty()}",
                )
            }
        }
    }
