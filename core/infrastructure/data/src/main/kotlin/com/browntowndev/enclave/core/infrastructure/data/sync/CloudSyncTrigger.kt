package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class CloudSyncTrigger
    @Inject
    constructor(
        private val workManager: WorkManager,
        private val loggingPort: LoggingPort,
        private val entitlementPort: EntitlementPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock = SystemClock(),
        @ApplicationScope @Suppress("unused") private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        private val userIdProvider: () -> String? = { null },
    ) {
        private val delegate =
            CloudSyncTriggerDelegate(
                workManager = workManager,
                loggingPort = loggingPort,
                entitlementPort = entitlementPort,
                userIdProvider = userIdProvider,
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
                clock = clock,
                scope = scope,
            )

        companion object {
            const val KEY_ORIGIN_UID = "origin_uid"
            const val WORK_SYNC = "enclave_sync"
            const val WORK_MEDIA_SYNC = "enclave_media_sync"
            const val WORK_FILE_SYNC = "enclave_file_sync"
            const val WORK_MEDIA_DOWNLOAD = "enclave_media_download"
            const val WORK_INITIAL_SYNC = "initial_sync_work"
            const val WORK_EMBEDDING_REGEN = "enclave_embedding_regen"
            const val WORK_ALL_TRIGGER = "all"
        }

        open fun trigger() {
            if (delegate.isSubscriptionBlocked(WORK_ALL_TRIGGER)) return
            triggerMetadata()
            triggerMedia()
            triggerMediaDownload()
            triggerFiles()
        }

        open fun triggerMetadata() {
            if (delegate.isSubscriptionBlocked(WORK_SYNC)) return
            val originUid = delegate.requireOriginUid(WORK_SYNC) ?: return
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
            if (delegate.isSubscriptionBlocked(WORK_MEDIA_SYNC)) return
            val originUid = delegate.requireOriginUid(WORK_MEDIA_SYNC) ?: return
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
            if (delegate.isSubscriptionBlocked(WORK_MEDIA_DOWNLOAD)) return
            val originUid = delegate.requireOriginUid(WORK_MEDIA_DOWNLOAD) ?: return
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
            if (delegate.isSubscriptionBlocked(WORK_FILE_SYNC)) return
            val originUid = delegate.requireOriginUid(WORK_FILE_SYNC) ?: return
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
            delegate.enqueuePurge(CloudPurgeWorker.TYPE_CHATS, cutoffMillis)
        }

        open fun triggerCloudMediaPurge(cutoffMillis: Long) {
            delegate.enqueuePurge(CloudPurgeWorker.TYPE_MEDIA, cutoffMillis)
        }

        open fun triggerCloudMemoriesPurge(cutoffMillis: Long) {
            delegate.enqueuePurge(CloudPurgeWorker.TYPE_MEMORIES, cutoffMillis)
        }

        open fun triggerCloudArtifactsPurge(cutoffMillis: Long) {
            delegate.enqueuePurge(CloudPurgeWorker.TYPE_ARTIFACTS, cutoffMillis)
        }
    }

internal const val ORIGIN_UID_MISMATCH_REASON = "origin_uid_mismatch"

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
