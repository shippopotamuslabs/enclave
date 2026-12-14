package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.sync.SyncPendingChangesUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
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
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncPendingChangesUseCase: SyncPendingChangesUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "SyncWorker"
            const val OPERATION_NAME = "cloud.sync"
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
            val originUid =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                )
            if (originUid == null) {
                recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return Result.failure()
            }

            return when (val outcome = syncPendingChangesUseCase()) {
                SyncPendingChangesUseCase.Outcome.Success -> {
                    loggingPort.debug(TAG, "Sync completed successfully")
                    Result.success()
                }
                is SyncPendingChangesUseCase.Outcome.Failed -> {
                    loggingPort.warning(TAG, "Sync failed: ${outcome.cause?.message}")
                    val errorType = outcome.cause.syncOperationErrorType()
                    recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", outcome.cause)
                    if (outcome.cause.isPermissionDenied()) Result.failure() else Result.retry()
                }
            }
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
                retryFallbackMessage = "sync_retry",
                failureFallbackMessage = "sync_failed",
            )
        }
    }
