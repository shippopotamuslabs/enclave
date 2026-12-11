package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.inference.RegenerateEmbeddingsUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Thin driving adapter (ENC-522): drains pending embedding batches via
 * [RegenerateEmbeddingsUseCase], forwarding progress to WorkManager.
 * Batch queue mechanics stay with [EmbeddingRegenerationCoordinator]
 * (same-module scheduling state, not a port).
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
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "EmbeddingRegenerationWorker"
        }

        override suspend fun doWork(): Result {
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
                false
            }
    }
