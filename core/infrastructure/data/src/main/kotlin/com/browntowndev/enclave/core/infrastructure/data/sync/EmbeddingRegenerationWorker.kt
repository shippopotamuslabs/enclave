package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.inference.RegenerateEmbeddingsUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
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
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "EmbeddingRegenerationWorker"
            const val OPERATION_NAME = "embedding.regeneration"
        }

        private var pendingFailure: WorkerFailureContext? = null

        override suspend fun doWork(): Result {
            pendingFailure = null
            val startedMs = clock.currentTimeMillis()
            val result = runWork()
            emitOutcomeFor(result, startedMs)
            return result
        }

        private suspend fun runWork(): Result {
            progressManager.setReindexing(true)
            return try {
                drainPendingBatches()
            } finally {
                progressManager.setReindexing(coordinator.hasPendingWork())
                coordinator.onWorkerFinished()
            }
        }

        private suspend fun drainPendingBatches(): Result {
            var pending = coordinator.consumePending()
            while (!pending.isEmpty()) {
                if (!runPendingBatch(pending)) {
                    return Result.retry()
                }
                pending = coordinator.consumePending()
            }
            return Result.success()
        }

        private suspend fun runPendingBatch(pending: PendingWork): Boolean =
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
                val errorType = DownloadHttpErrors.operationErrorType(e)
                recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", e)
                false
            }

        private fun recordFailure(
            errorType: OperationErrorType,
            boundedMessage: String,
            throwable: Throwable? = null,
        ) {
            pendingFailure = WorkerFailureContext(errorType, boundedMessage, throwable)
        }

        private suspend fun emitOutcomeFor(
            result: Result,
            startedMs: Long,
        ) {
            WorkerOperationTelemetry.emitForResult(
                telemetryEventPort = telemetryEventPort,
                logger = loggingPort,
                tag = TAG,
                operationName = OPERATION_NAME,
                result = result,
                startedMs = startedMs,
                nowMs = clock.currentTimeMillis(),
                retryAttempt = runAttemptCount,
                pendingFailure = pendingFailure,
                retryFallbackMessage = "embedding_retry",
                failureFallbackMessage = "embedding_failed",
            )
        }
    }
