package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.DownloadLibraryBlobsFromCloudUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-522, generalized ENC-1087): verifies origin UID,
 * delegates to [DownloadLibraryBlobsFromCloudUseCase], maps outcome to WorkManager.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class MediaCloudDownloadWorker
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val downloadLibraryBlobsFromCloudUseCase: DownloadLibraryBlobsFromCloudUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "media_download_retry"

        override val telemetryFailureFallbackMessage: String = "media_download_failed"

        companion object {
            private const val TAG = "MediaCloudDownloadWorker"
            const val OPERATION_NAME = "media.cloud.download"
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                )
            if (userId == null) {
                recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return WorkerRunResult.failure()
            }

            return when (val outcome = downloadLibraryBlobsFromCloudUseCase(userId)) {
                DownloadLibraryBlobsFromCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring library download")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "vault_locked")
                    WorkerRunResult.retry()
                }
                DownloadLibraryBlobsFromCloudUseCase.Outcome.NoWork -> WorkerRunResult.success()
                DownloadLibraryBlobsFromCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting library download: auth or vault state changed")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "session_aborted")
                    WorkerRunResult.failure()
                }
                is DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isNotEmpty()) {
                        outcome.failures.primaryFailureContext()?.let { recorder.recordFailure(it) }
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }
    }
