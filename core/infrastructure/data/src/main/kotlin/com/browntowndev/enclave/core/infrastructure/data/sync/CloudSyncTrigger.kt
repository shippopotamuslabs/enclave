package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class CloudSyncTrigger
    @Inject
    constructor(
        private val workManager: WorkManager,
        private val loggingPort: LoggingPort,
        private val entitlementPort: EntitlementPort,
        private val userIdProvider: () -> String? = { null },
    ) {
        companion object {
            private const val TAG = "CloudSyncTrigger"
            const val KEY_ORIGIN_UID = "origin_uid"
            const val WORK_SYNC = "enclave_sync"
            const val WORK_MEDIA_SYNC = "enclave_media_sync"
            const val WORK_FILE_SYNC = "enclave_file_sync"
            const val WORK_MEDIA_DOWNLOAD = "enclave_media_download"
            const val WORK_INITIAL_SYNC = "initial_sync_work"
            const val WORK_EMBEDDING_REGEN = "enclave_embedding_regen"
        }

        private fun isSubscriptionBlocked(): Boolean {
            if (entitlementPort.entitlementState.value is EntitlementState.NotEntitled) {
                loggingPort.debug(TAG, "Skipping sync enqueue: subscription required")
                return true
            }
            return false
        }

        private fun requireOriginUid(): String? {
            val uid = userIdProvider()?.takeIf { it.isNotBlank() }
            if (uid == null) {
                loggingPort.debug(TAG, "Skipping sync enqueue: no signed-in user")
            }
            return uid
        }

        open fun trigger() {
            if (isSubscriptionBlocked()) return
            triggerMetadata()
            triggerMedia()
            triggerMediaDownload()
            triggerFiles()
        }

        open fun triggerMetadata() {
            if (isSubscriptionBlocked()) return
            val originUid = requireOriginUid() ?: return
            loggingPort.debug(TAG, "Enqueuing $WORK_SYNC (APPEND_OR_REPLACE)")
            workManager.enqueueUniqueWork(
                WORK_SYNC,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setInputData(workDataOf(KEY_ORIGIN_UID to originUid))
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    ).build(),
            )
        }

        open fun triggerMedia() {
            if (isSubscriptionBlocked()) return
            val originUid = requireOriginUid() ?: return
            loggingPort.debug(TAG, "Enqueuing $WORK_MEDIA_SYNC (REPLACE)")
            workManager.enqueueUniqueWork(
                WORK_MEDIA_SYNC,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<MediaCloudSyncWorker>()
                    .setInputData(workDataOf(KEY_ORIGIN_UID to originUid))
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    ).build(),
            )
        }

        open fun triggerMediaDownload() {
            if (isSubscriptionBlocked()) return
            val originUid = requireOriginUid() ?: return
            loggingPort.debug(TAG, "Enqueuing $WORK_MEDIA_DOWNLOAD (KEEP)")
            workManager.enqueueUniqueWork(
                WORK_MEDIA_DOWNLOAD,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<MediaCloudDownloadWorker>()
                    .setInputData(workDataOf(KEY_ORIGIN_UID to originUid))
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    ).build(),
            )
        }

        open fun triggerFiles() {
            if (isSubscriptionBlocked()) return
            val originUid = requireOriginUid() ?: return
            loggingPort.debug(TAG, "Enqueuing $WORK_FILE_SYNC (REPLACE)")
            workManager.enqueueUniqueWork(
                WORK_FILE_SYNC,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<MessageFileCloudSyncWorker>()
                    .setInputData(workDataOf(KEY_ORIGIN_UID to originUid))
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    ).build(),
            )
        }

        open fun cancelAllSyncWork() {
            loggingPort.debug(TAG, "Cancelling all sync WorkManager jobs")
            listOf(
                WORK_SYNC,
                WORK_MEDIA_SYNC,
                WORK_FILE_SYNC,
                WORK_MEDIA_DOWNLOAD,
                WORK_INITIAL_SYNC,
                WORK_EMBEDDING_REGEN,
                "cloud_purge_${CloudPurgeWorker.TYPE_CHATS}",
                "cloud_purge_${CloudPurgeWorker.TYPE_MEDIA}",
                "cloud_purge_${CloudPurgeWorker.TYPE_MEMORIES}",
                "cloud_purge_${CloudPurgeWorker.TYPE_ARTIFACTS}",
            ).forEach { uniqueWorkName ->
                workManager.cancelUniqueWork(uniqueWorkName)
            }
        }

        open fun triggerCloudChatsPurge(cutoffMillis: Long) {
            enqueuePurge(CloudPurgeWorker.TYPE_CHATS, cutoffMillis)
        }

        open fun triggerCloudMediaPurge(cutoffMillis: Long) {
            enqueuePurge(CloudPurgeWorker.TYPE_MEDIA, cutoffMillis)
        }

        open fun triggerCloudMemoriesPurge(cutoffMillis: Long) {
            enqueuePurge(CloudPurgeWorker.TYPE_MEMORIES, cutoffMillis)
        }

        open fun triggerCloudArtifactsPurge(cutoffMillis: Long) {
            enqueuePurge(CloudPurgeWorker.TYPE_ARTIFACTS, cutoffMillis)
        }

        private fun enqueuePurge(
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
                            .putString(KEY_ORIGIN_UID, originUid)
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

internal fun verifySyncOriginUid(
    originUid: String?,
    currentUid: String?,
    loggingPort: LoggingPort,
    tag: String,
): String? {
    val expected = originUid?.takeIf { it.isNotBlank() }
    val actual = currentUid?.takeIf { it.isNotBlank() }
    if (actual == null || expected == null || expected != actual) {
        loggingPort.warning(
            tag,
            "Aborting sync worker: origin UID missing or mismatched with current signed-in user",
        )
        return null
    }
    return actual
}
