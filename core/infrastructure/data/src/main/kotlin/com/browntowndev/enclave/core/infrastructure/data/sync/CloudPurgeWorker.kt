package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.sync.CloudPurgeType
import com.browntowndev.enclave.application.usecase.sync.PurgeCloudDataUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-262): translates the purge-type input into
 * a [CloudPurgeType], calls [PurgeCloudDataUseCase] once, and maps the
 * outcome to a WorkManager result.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class CloudPurgeWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val purgeCloudDataUseCase: PurgeCloudDataUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "CloudPurgeWorker"
            const val OPERATION_NAME = "cloud.purge"
            const val KEY_PURGE_TYPE = "purge_type"
            const val KEY_PURGE_CUTOFF_MILLIS = "purge_cutoff_millis"

            const val TYPE_CHATS = "CHATS"
            const val TYPE_MEDIA = "MEDIA"
            const val TYPE_MEMORIES = "MEMORIES"
            const val TYPE_ARTIFACTS = "ARTIFACTS"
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

            val purgeType =
                when (inputData.getString(KEY_PURGE_TYPE)) {
                    TYPE_CHATS -> CloudPurgeType.CHATS
                    TYPE_MEDIA -> CloudPurgeType.MEDIA
                    TYPE_MEMORIES -> CloudPurgeType.MEMORIES
                    TYPE_ARTIFACTS -> CloudPurgeType.ARTIFACTS
                    else -> {
                        loggingPort.error(TAG, "Unknown purge type: ${inputData.getString(KEY_PURGE_TYPE)}")
                        recordFailure(OperationErrorType.VALIDATION_FAILED, "unknown_purge_type")
                        return Result.failure()
                    }
                }
            // Fail closed (ENC-632): a purge without its confirmation-time
            // cutoff must never fall back to unbounded deletion. Work queued
            // by an older app version has no cutoff; the user can re-run the
            // delete-all action under the new build.
            val cutoffMillis = inputData.getLong(KEY_PURGE_CUTOFF_MILLIS, 0L)
            if (cutoffMillis <= 0L) {
                loggingPort.error(TAG, "Cloud purge missing cutoff for type: $purgeType; refusing unbounded purge")
                recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_cutoff")
                return Result.failure()
            }
            loggingPort.debug(TAG, "Starting cloud purge for type: $purgeType with cutoff=$cutoffMillis")

            return when (val outcome = purgeCloudDataUseCase(purgeType, cutoffMillis)) {
                PurgeCloudDataUseCase.Outcome.Success -> {
                    loggingPort.debug(TAG, "Cloud purge successful for type: $purgeType")
                    Result.success()
                }
                is PurgeCloudDataUseCase.Outcome.Failed -> {
                    loggingPort.warning(TAG, "Cloud purge failed for type: $purgeType, error: ${outcome.cause?.message}")
                    val errorType = outcome.cause.syncOperationErrorType()
                    recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", outcome.cause)
                    Result.retry()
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
                retryFallbackMessage = "cloud_purge_retry",
                failureFallbackMessage = "cloud_purge_failed",
            )
        }
    }
