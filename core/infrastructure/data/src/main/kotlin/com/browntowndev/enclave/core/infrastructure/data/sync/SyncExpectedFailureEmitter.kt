package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bundled EXPECTED-failure emission for non-worker sync layers (ENC-1183):
 * holds the emit use case, logger, and clock once so each branch passes
 * only its tag, operation name, error type, and bounded message. Routes
 * through [WorkerOperationTelemetry.emit] with the shared
 * expected-failure outcome shape (null latency/retry), so emission
 * failure degrades to a local warning and `CancellationException`
 * propagates emitting nothing.
 */
@Singleton
internal class SyncExpectedFailureEmitter
    @Inject
    constructor(
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val logger: LoggingPort,
        private val clock: Clock,
    ) {
        suspend fun emitExpectedFailure(
            tag: String,
            operationName: String,
            errorType: OperationErrorType,
            boundedMessage: String,
        ) {
            WorkerOperationTelemetry.emit(
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
                logger = logger,
                tag = tag,
                outcome =
                    WorkerOperationTelemetry.expectedFailureOutcome(
                        operationName = operationName,
                        nowMs = clock.currentTimeMillis(),
                        failure = WorkerFailureContext(errorType, boundedMessage),
                    ),
            )
        }
    }
