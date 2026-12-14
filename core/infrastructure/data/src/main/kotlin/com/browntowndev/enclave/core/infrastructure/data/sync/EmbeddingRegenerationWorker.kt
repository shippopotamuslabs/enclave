package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.inference.RegenerateEmbeddingsUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Thin driving adapter (ENC-522): drains pending embedding batches via
 * [RegenerateEmbeddingsUseCase], forwarding progress to WorkManager.
 * Batch queue mechanics stay with [EmbeddingRegenerationCoordinator]
 * (same-module scheduling state, not a port).
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class EmbeddingRegenerationWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val coordinator: EmbeddingRegenerationCoordinator,
        private val regenerateEmbeddingsUseCase: RegenerateEmbeddingsUseCase,
        private val progressManager: EmbeddingProgressManager,
        private val loggingPort: LoggingPort,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, telemetryEventPort, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "embedding_retry"

        override val telemetryFailureFallbackMessage: String = "embedding_failed"

        companion object {
            private const val TAG = "EmbeddingRegenerationWorker"
            const val OPERATION_NAME = "embedding.regeneration"
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            // Coordinator/progress calls sit outside runPendingBatch's
            // guard: wrap the whole body so their failures record a
            // bounded failure and retry instead of escaping doWork,
            // and guard the finally calls so they cannot mask an
            // in-flight cancellation or replace the batch result (ENC-842).
            try {
                progressManager.setReindexing(true)
                return try {
                    drainPendingBatches(recorder)
                } finally {
                    runGuardedCleanup { progressManager.setReindexing(coordinator.hasPendingWork()) }
                    runGuardedCleanup { coordinator.onWorkerFinished() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errorType = e.genericOperationErrorType()
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                return WorkerRunResult.retry()
            }
        }

        private suspend fun drainPendingBatches(recorder: WorkerFailureRecorder): WorkerRunResult {
            var pending = coordinator.consumePending()
            while (!pending.isEmpty()) {
                if (!runPendingBatch(recorder, pending)) {
                    return WorkerRunResult.retry()
                }
                pending = coordinator.consumePending()
            }
            return WorkerRunResult.success()
        }

        private suspend fun runGuardedCleanup(cleanup: suspend () -> Unit) {
            try {
                cleanup()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cleanup failure must not mask the in-flight outcome.
            }
        }

        private suspend fun runPendingBatch(
            recorder: WorkerFailureRecorder,
            pending: PendingWork,
        ): Boolean =
            try {
                regenerateEmbeddingsUseCase(
                    fullScanPending = pending.fullScanPending,
                    messageIds = pending.messageIds,
                    memoryIds = pending.memoryIds,
                    documentIds = pending.documentIds,
                    onDocumentParseFailed = { id, error ->
                        loggingPort.error(TAG, "Failed to parse document JSON for re-embedding $id", error)
                    },
                    onProgress = { current, total, fraction ->
                        setProgress(
                            workDataOf(
                                "current" to current,
                                "total" to total,
                                "fraction" to fraction,
                            ),
                        )
                    },
                )
                true
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                loggingPort.error(TAG, "Embedding regeneration failed", e)
                coordinator.markFailed(pending)
                val errorType = e.genericOperationErrorType()
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                false
            }
    }
