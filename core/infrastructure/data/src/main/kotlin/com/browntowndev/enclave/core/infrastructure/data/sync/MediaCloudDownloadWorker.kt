package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.sync.DownloadStudioMediaFromCloudUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-522): verifies origin UID, delegates to
 * [DownloadStudioMediaFromCloudUseCase], maps outcome to WorkManager.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class MediaCloudDownloadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val downloadStudioMediaFromCloudUseCase: DownloadStudioMediaFromCloudUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "MediaCloudDownloadWorker"
            const val OPERATION_NAME = "media.cloud.download"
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
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                )
            if (userId == null) {
                recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return Result.failure()
            }

            return when (val outcome = downloadStudioMediaFromCloudUseCase(userId)) {
                DownloadStudioMediaFromCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring media download")
                    recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "vault_locked")
                    Result.retry()
                }
                DownloadStudioMediaFromCloudUseCase.Outcome.NoWork -> Result.success()
                DownloadStudioMediaFromCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting media download: auth or vault state changed")
                    recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "session_aborted")
                    Result.failure()
                }
                is DownloadStudioMediaFromCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isNotEmpty()) {
                        recordCompletedFailures(outcome.failures)
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }

        private fun recordCompletedFailures(failures: List<Throwable>) {
            val primary = failures.primarySyncFailure()
            val errorType = primary.syncOperationErrorType()
            recordFailure(errorType, "${errorType.code} failures=${failures.size}", primary)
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
                retryFallbackMessage = "media_download_retry",
                failureFallbackMessage = "media_download_failed",
            )
        }
    }
