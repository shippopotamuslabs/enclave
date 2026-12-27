package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.CloudPurgeType
import com.browntowndev.enclave.application.usecase.sync.PurgeCloudDataUseCase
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
 * Thin driving adapter (ENC-262): translates the purge-type input into
 * a [CloudPurgeType], calls [PurgeCloudDataUseCase] once, and maps the
 * outcome to a WorkManager result.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class CloudPurgeWorker
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val purgeCloudDataUseCase: PurgeCloudDataUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "cloud_purge_retry"

        override val telemetryFailureFallbackMessage: String = "cloud_purge_failed"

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

            val purgeType =
                when (inputData.getString(KEY_PURGE_TYPE)) {
                    TYPE_CHATS -> CloudPurgeType.CHATS
                    TYPE_MEDIA -> CloudPurgeType.MEDIA
                    TYPE_MEMORIES -> CloudPurgeType.MEMORIES
                    TYPE_ARTIFACTS -> CloudPurgeType.ARTIFACTS
                    else -> {
                        loggingPort.error(TAG, "Unknown purge type: ${inputData.getString(KEY_PURGE_TYPE)}")
                        recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "unknown_purge_type")
                        return WorkerRunResult.failure()
                    }
                }
            // Fail closed (ENC-632): a purge without its confirmation-time
            // cutoff must never fall back to unbounded deletion. Work queued
            // by an older app version has no cutoff; the user can re-run the
            // delete-all action under the new build.
            val cutoffMillis = inputData.getLong(KEY_PURGE_CUTOFF_MILLIS, 0L)
            if (cutoffMillis <= 0L) {
                loggingPort.error(TAG, "Cloud purge missing cutoff for type: $purgeType; refusing unbounded purge")
                recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_cutoff")
                return WorkerRunResult.failure()
            }
            loggingPort.debug(TAG, "Starting cloud purge for type: $purgeType with cutoff=$cutoffMillis")

            return when (val outcome = purgeCloudDataUseCase(purgeType, cutoffMillis)) {
                PurgeCloudDataUseCase.Outcome.Success -> {
                    loggingPort.debug(TAG, "Cloud purge successful for type: $purgeType")
                    WorkerRunResult.success()
                }
                is PurgeCloudDataUseCase.Outcome.Failed -> {
                    loggingPort.warning(TAG, "Cloud purge failed for type: $purgeType, error: ${outcome.cause?.message}")
                    val errorType = outcome.cause.syncOperationErrorType()
                    recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, outcome.cause))
                    WorkerRunResult.retry()
                }
            }
        }
    }
