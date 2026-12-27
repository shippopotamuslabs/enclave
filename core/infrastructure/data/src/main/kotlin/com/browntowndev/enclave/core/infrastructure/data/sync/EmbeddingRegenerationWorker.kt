package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.inference.RegenerateEmbeddingsUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Thin driving adapter (ENC-522): drains pending embedding batches via
 * [RegenerateEmbeddingsUseCase], forwarding progress to WorkManager and a persistent
 * foreground notification. Batch queue mechanics stay with [EmbeddingRegenerationCoordinator].
 */
@HiltWorker
class EmbeddingRegenerationWorker
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val coordinator: EmbeddingRegenerationCoordinator,
        private val regenerateEmbeddingsUseCase: RegenerateEmbeddingsUseCase,
        private val cryptoManager: CryptoManagerPort,
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG
        override val telemetryRetryFallbackMessage: String = "embedding_retry"
        override val telemetryFailureFallbackMessage: String = "embedding_failed"

        companion object {
            private const val TAG = "EmbeddingRegenerationWorker"
            const val OPERATION_NAME = "embedding.regeneration"
            const val KEY_CURRENT = "current"
            const val KEY_TOTAL = "total"
            const val KEY_FRACTION = "fraction"
            const val KEY_ERROR = "error"
            private const val MAX_RETRY_ATTEMPTS = 3
            private const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L
        }

        override suspend fun getForegroundInfo(): ForegroundInfo {
            SyncForegroundNotificationHelper.ensureChannel(applicationContext)
            return SyncForegroundNotificationHelper.buildForegroundInfo(
                context = applicationContext,
                notificationId = SyncForegroundNotificationHelper.EMBEDDING_INDEXING_NOTIFICATION_ID,
                title = "Indexing Enclave data",
                text = "Indexing messages and memories...",
            )
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            if (!cryptoManager.hasCachedKey()) {
                loggingPort.info(TAG, "Deferring embedding indexing while vault is locked")
                runGuardedCleanup { coordinator.deferPending() }
                return WorkerRunResult.success()
            }

            try {
                return try {
                    drainPendingBatches(recorder)
                } finally {
                    runGuardedCleanup { coordinator.onWorkerFinished() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errorType = e.genericOperationErrorType()
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                return if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                    WorkerRunResult.retry()
                } else {
                    runGuardedCleanup { coordinator.markTerminallyFailed() }
                    WorkerRunResult.failure(workDataOf(KEY_ERROR to (e.message ?: "Indexing failed")))
                }
            }
        }

        private suspend fun drainPendingBatches(recorder: WorkerFailureRecorder): WorkerRunResult {
            var pending = coordinator.consumePending(includePersistedFallback = true)
            if (pending.isEmpty()) {
                coordinator.markCompletedIfIdle()
                return WorkerRunResult.success()
            }

            SyncForegroundNotificationHelper.ensureChannel(applicationContext)
            trySetSyncForeground(getForegroundInfo(), loggingPort, TAG)

            while (!pending.isEmpty()) {
                val batchResult = runPendingBatch(recorder, pending)
                if (batchResult != null) return batchResult
                pending = coordinator.consumePending(includePersistedFallback = false)
            }
            coordinator.markCompletedIfIdle()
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

        @Suppress("ReturnCount")
        private suspend fun runPendingBatch(
            recorder: WorkerFailureRecorder,
            pending: PendingWork,
        ): WorkerRunResult? =
            try {
                var lastNotificationUpdateMs = 0L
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
                                KEY_CURRENT to current,
                                KEY_TOTAL to total,
                                KEY_FRACTION to fraction,
                            ),
                        )
                        lastNotificationUpdateMs =
                            maybeUpdateForegroundNotification(
                                current = current,
                                total = total,
                                fraction = fraction,
                                lastNotificationUpdateMs = lastNotificationUpdateMs,
                            )
                    },
                )
                null
            } catch (c: CancellationException) {
                throw c
            } catch (e: EmbeddingModelNotReadyException) {
                loggingPort.info(TAG, "Deferring embedding indexing until embedding model is installed: ${e.message}")
                WorkerRunResult.success()
            } catch (e: Exception) {
                handleBatchFailure(e, recorder, pending)
            }

        private suspend fun maybeUpdateForegroundNotification(
            current: Int,
            total: Int,
            fraction: Float,
            lastNotificationUpdateMs: Long,
        ): Long {
            val now = clock.currentTimeMillis()
            if (current != 0 && current != total && now - lastNotificationUpdateMs < NOTIFICATION_UPDATE_INTERVAL_MS) {
                return lastNotificationUpdateMs
            }
            val text =
                if (total > 0) {
                    "Indexing items ($current/$total)..."
                } else {
                    "Indexing messages and memories..."
                }
            trySetSyncForeground(
                SyncForegroundNotificationHelper.buildForegroundInfo(
                    context = applicationContext,
                    notificationId = SyncForegroundNotificationHelper.EMBEDDING_INDEXING_NOTIFICATION_ID,
                    title = "Indexing Enclave data",
                    text = text,
                    progressFraction = if (total > 0) fraction else null,
                ),
                loggingPort,
                TAG,
            )
            return now
        }

        private suspend fun handleBatchFailure(
            e: Exception,
            recorder: WorkerFailureRecorder,
            pending: PendingWork,
        ): WorkerRunResult {
            loggingPort.error(TAG, "Embedding regeneration failed", e)
            val errorType = e.genericOperationErrorType()
            recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
            return if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                coordinator.markFailed(pending)
                WorkerRunResult.retry()
            } else {
                runGuardedCleanup { coordinator.markTerminallyFailed() }
                WorkerRunResult.failure(workDataOf(KEY_ERROR to (e.message ?: "Indexing failed")))
            }
        }
    }
