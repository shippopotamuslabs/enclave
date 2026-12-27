package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.SyncPendingChangesUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-262): verifies the origin UID from its
 * input, calls [SyncPendingChangesUseCase] once, and maps the outcome
 * to a WorkManager result. Permission-denied classification stays here
 * because it inspects Firebase exception types owned by this module.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class SyncWorker
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncPendingChangesUseCase: SyncPendingChangesUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "sync_retry"

        override val telemetryFailureFallbackMessage: String = "sync_failed"

        companion object {
            private const val TAG = "SyncWorker"
            const val OPERATION_NAME = "cloud.sync"
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val originUid =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                )
            if (originUid == null) {
                recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return WorkerRunResult.failure()
            }

            return when (val outcome = syncPendingChangesUseCase()) {
                SyncPendingChangesUseCase.Outcome.Success -> {
                    loggingPort.debug(TAG, "Sync completed successfully")
                    WorkerRunResult.success()
                }
                is SyncPendingChangesUseCase.Outcome.Failed -> {
                    loggingPort.warning(TAG, "Sync failed: ${outcome.cause?.message}")
                    val errorType = outcome.cause.syncOperationErrorType()
                    recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, outcome.cause))
                    if (outcome.cause.isPermissionDenied()) WorkerRunResult.failure() else WorkerRunResult.retry()
                }
            }
        }
    }
