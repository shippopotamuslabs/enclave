package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.application.usecase.telemetry.UploadTelemetryUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerResultKind
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-262): calls [UploadTelemetryUseCase] once
 * and maps its outcome. Entitlement/consent gating and batch upload
 * sequencing live in the use case / upload port adapter.
 *
 * Outcome emission (ENC-1183): this worker deliberately stays a plain
 * [CoroutineWorker] (it is not moved onto `TelemetryCoroutineWorker`),
 * but emits exactly one outcome per `doWork()` through the shared
 * [WorkerOperationTelemetry.emitForResult] path — success for
 * uploaded/skipped, EXPECTED failure for a failed upload (which keeps
 * the retry result, so the failure row enters the outbox for the next
 * drain). A `CancellationException` from the use case propagates
 * before emission, emitting nothing.
 */
@HiltWorker
class TelemetryUploadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val uploadTelemetryUseCase: UploadTelemetryUseCase,
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "TelemetryUploadWorker"
            const val OPERATION_NAME = "telemetry.upload"
        }

        override suspend fun doWork(): ListenableWorker.Result {
            val startedMs = clock.currentTimeMillis()
            return when (val outcome = uploadTelemetryUseCase()) {
                UploadTelemetryUseCase.Outcome.Uploaded,
                UploadTelemetryUseCase.Outcome.Skipped,
                -> {
                    emitOutcome(WorkerResultKind.SUCCESS, null, startedMs)
                    ListenableWorker.Result.success()
                }
                is UploadTelemetryUseCase.Outcome.Failed -> {
                    loggingPort.warning(
                        TAG,
                        "Telemetry upload worker failed: ${TelemetryPiiScrubber.scrub(outcome.cause?.message).orEmpty()}",
                    )
                    val failure =
                        WorkerFailureContext(
                            outcome.cause.genericOperationErrorType(),
                            "telemetry_upload_failed",
                            outcome.cause,
                        )
                    emitOutcome(WorkerResultKind.RETRY, failure, startedMs)
                    ListenableWorker.Result.retry()
                }
            }
        }

        private suspend fun emitOutcome(
            resultKind: WorkerResultKind,
            pendingFailure: WorkerFailureContext?,
            startedMs: Long,
        ) {
            WorkerOperationTelemetry.emitForResult(
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
                logger = loggingPort,
                tag = TAG,
                operationName = OPERATION_NAME,
                resultKind = resultKind,
                startedMs = startedMs,
                nowMs = clock.currentTimeMillis(),
                retryAttempt = runAttemptCount,
                pendingFailure = pendingFailure,
                retryFallbackMessage = "telemetry_upload_retry",
                failureFallbackMessage = "telemetry_upload_failed",
            )
        }
    }
