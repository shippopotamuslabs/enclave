package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bundled EXPECTED-failure emission for the model-download orchestrator
 * layer (ENC-1187): mirrors `SyncExpectedFailureEmitter` (ENC-1183) —
 * holds the emit use case, logger, clock, and application scope once so
 * each branch passes only its tag, operation name, error type, and
 * bounded message. Routes through [WorkerOperationTelemetry.emit] with
 * the shared expected-failure outcome shape (null latency/retry), so
 * emission failure degrades to a local warning and
 * `CancellationException` propagates emitting nothing.
 *
 * Orchestrator-layer sites only: these failures never enqueue work, so
 * the worker-level `model.download` outcome (ENC-834) cannot also fire
 * for the same failure. [emitExpectedFailureAsync] serves the two
 * non-suspend orchestrator surfaces (`initializeWithStartupResult`,
 * `setError`): emission rides the injected application scope, mirroring
 * `CloudSyncTriggerDelegate.emitSkipped` (ENC-1183).
 */
@Singleton
class DownloadExpectedFailureEmitter
    @Inject
    constructor(
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val logger: LoggingPort,
        private val clock: Clock,
        @ApplicationScope private val scope: CoroutineScope,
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

        /** Non-suspend surface entry: launches the emission on the application scope. */
        fun emitExpectedFailureAsync(
            tag: String,
            operationName: String,
            errorType: OperationErrorType,
            boundedMessage: String,
        ) {
            scope.launch {
                emitExpectedFailure(
                    tag = tag,
                    operationName = operationName,
                    errorType = errorType,
                    boundedMessage = boundedMessage,
                )
            }
        }
    }
