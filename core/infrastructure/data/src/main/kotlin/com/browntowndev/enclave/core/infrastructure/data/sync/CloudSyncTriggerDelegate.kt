package com.browntowndev.enclave.core.infrastructure.data.sync
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal const val TAG = "CloudSyncTrigger"

internal const val OPERATION_SYNC_ENQUEUE = "cloud.sync.enqueue"

internal class CloudSyncTriggerDelegate(
    private val workManager: WorkManager,
    private val loggingPort: LoggingPort,
    private val entitlementPort: EntitlementPort,
    private val userIdProvider: () -> String?,
    private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    fun isSubscriptionBlocked(work: String): Boolean {
        if (entitlementPort.entitlementState.value is EntitlementState.NotEntitled) {
            loggingPort.debug(TAG, "Skipping sync enqueue: subscription required")
            emitSkipped(work, OperationErrorType.AUTH_NOT_ENTITLED, "subscription_required")
            return true
        }
        return false
    }

    fun requireOriginUid(work: String): String? {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() }
        if (uid == null) {
            loggingPort.debug(TAG, "Skipping sync enqueue: no signed-in user")
            emitSkipped(work, OperationErrorType.AUTH_UNAUTHENTICATED, "no_signed_in_user")
        }
        return uid
    }

    // Non-suspend trigger surface (ENC-1183): outcome emission rides the
    // injected scope; a cancelled scope launches nothing, so cancellation
    // emits no outcome. WorkManager enqueue behavior is unchanged.
    private fun emitSkipped(
        work: String,
        errorType: OperationErrorType,
        reason: String,
    ) {
        scope.launch {
            WorkerOperationTelemetry.emitExpectedFailure(
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
                logger = loggingPort,
                tag = TAG,
                operationName = OPERATION_SYNC_ENQUEUE,
                errorType = errorType,
                boundedMessage = "$reason;work=$work",
                nowMs = clock.currentTimeMillis(),
            )
        }
    }

    fun enqueuePurge(
        type: String,
        cutoffMillis: Long,
    ) {
        val originUid = requireOriginUid("cloud_purge_$type") ?: return
        loggingPort.debug(TAG, "Enqueuing cloud purge: $type")
        workManager.enqueueUniqueWork(
            "cloud_purge_$type",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<CloudPurgeWorker>()
                .setInputData(
                    Data
                        .Builder()
                        .putString(CloudPurgeWorker.KEY_PURGE_TYPE, type)
                        .putString(CloudSyncTrigger.KEY_ORIGIN_UID, originUid)
                        .putLong(CloudPurgeWorker.KEY_PURGE_CUTOFF_MILLIS, cutoffMillis)
                        .build(),
                ).setConstraints(
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                ).build(),
        )
    }
}
