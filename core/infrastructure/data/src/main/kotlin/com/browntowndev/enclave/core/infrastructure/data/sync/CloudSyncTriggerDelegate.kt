package com.browntowndev.enclave.core.infrastructure.data.sync
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState

internal const val TAG = "CloudSyncTrigger"

internal class CloudSyncTriggerDelegate(
    private val workManager: WorkManager,
    private val loggingPort: LoggingPort,
    private val entitlementPort: EntitlementPort,
    private val userIdProvider: () -> String?,
) {
    fun isSubscriptionBlocked(): Boolean {
        if (entitlementPort.entitlementState.value is EntitlementState.NotEntitled) {
            loggingPort.debug(TAG, "Skipping sync enqueue: subscription required")
            return true
        }
        return false
    }

    fun requireOriginUid(): String? {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() }
        if (uid == null) {
            loggingPort.debug(TAG, "Skipping sync enqueue: no signed-in user")
        }
        return uid
    }

    fun enqueuePurge(
        type: String,
        cutoffMillis: Long,
    ) {
        val originUid = requireOriginUid() ?: return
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
