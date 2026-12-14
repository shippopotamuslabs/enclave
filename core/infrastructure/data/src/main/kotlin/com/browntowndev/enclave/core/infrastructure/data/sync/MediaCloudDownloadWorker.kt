package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.sync.DownloadStudioMediaFromCloudUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerResult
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
    ) : TelemetryCoroutineWorker(context, params, telemetryEventPort, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "media_download_retry"

        override val telemetryFailureFallbackMessage: String = "media_download_failed"
        companion object {
            private const val TAG = "MediaCloudDownloadWorker"
            const val OPERATION_NAME = "media.cloud.download"
        }

        internal override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerResult {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                )
            if (userId == null) {
                recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return WorkerResult.failure()
            }

            return when (val outcome = downloadStudioMediaFromCloudUseCase(userId)) {
                DownloadStudioMediaFromCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring media download")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "vault_locked")
                    WorkerResult.retry()
                }
                DownloadStudioMediaFromCloudUseCase.Outcome.NoWork -> WorkerResult.success()
                DownloadStudioMediaFromCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting media download: auth or vault state changed")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "session_aborted")
                    WorkerResult.failure()
                }
                is DownloadStudioMediaFromCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isNotEmpty()) {
                        outcome.failures.primaryFailureContext()?.let { recorder.recordFailure(it) }
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }

    }
