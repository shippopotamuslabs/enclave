package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.cac.CacArtifactIngestSchedulerPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WorkManager-backed [CacArtifactIngestSchedulerPort] (ENC-1091): one
 * unique pull per session; a repeated enqueue keeps the pending/running
 * chain, whose retry policy resumes an interrupted transfer.
 */
@Singleton
class WorkManagerCacArtifactIngestScheduler
    @Inject
    constructor(
        private val workManager: WorkManager,
    ) : CacArtifactIngestSchedulerPort {
        override fun enqueue(
            sessionId: String,
            chatId: String?,
            originMessageId: String?,
        ) {
            val request =
                OneTimeWorkRequestBuilder<CacArtifactIngestWorker>()
                    .setInputData(
                        workDataOf(
                            CacArtifactIngestWorker.KEY_SESSION_ID to sessionId,
                            CacArtifactIngestWorker.KEY_CHAT_ID to chatId,
                            CacArtifactIngestWorker.KEY_MESSAGE_ID to originMessageId,
                        ),
                    ).build()
            workManager.enqueueUniqueWork(workName(sessionId), ExistingWorkPolicy.KEEP, request)
        }

        private fun workName(sessionId: String): String = WORK_NAME_PREFIX + sessionId

        private companion object {
            const val WORK_NAME_PREFIX: String = "cac_artifact_ingest_"
        }
    }
