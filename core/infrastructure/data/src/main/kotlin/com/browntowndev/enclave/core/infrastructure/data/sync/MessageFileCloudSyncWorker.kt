package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.SyncMessageFilesToCloudUseCase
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
 * Thin driving adapter (ENC-522): verifies origin UID, delegates to
 * [SyncMessageFilesToCloudUseCase], triggers metadata sync on clean
 * completion, and maps the outcome to WorkManager.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class MessageFileCloudSyncWorker
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncMessageFilesToCloudUseCase: SyncMessageFilesToCloudUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val syncTrigger: CloudSyncTrigger,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "messagefile_sync_retry"

        override val telemetryFailureFallbackMessage: String = "messagefile_sync_failed"

        companion object {
            private const val TAG = "MessageFileSyncWorker"
            const val OPERATION_NAME = "messagefile.cloud.sync"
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

            return when (val outcome = syncMessageFilesToCloudUseCase(userId)) {
                SyncMessageFilesToCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring file sync")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "vault_locked")
                    WorkerRunResult.retry()
                }
                SyncMessageFilesToCloudUseCase.Outcome.NoWork -> WorkerRunResult.success()
                SyncMessageFilesToCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting file sync: auth or vault state changed")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "session_aborted")
                    WorkerRunResult.failure()
                }
                is SyncMessageFilesToCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isEmpty()) {
                        syncTrigger.triggerMetadata()
                    } else {
                        outcome.failures.primaryFailureContext()?.let { recorder.recordFailure(it) }
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }
    }
