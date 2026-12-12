package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** Cloud data categories a purge run can target (ENC-262). */
enum class CloudPurgeType {
    CHATS,
    MEDIA,
    MEMORIES,
    ARTIFACTS,
}

/**
 * Application entry point for cloud purge runs (ENC-262). Driving
 * workers translate their input into a [CloudPurgeType] and call only
 * this use case.
 */
class PurgeCloudDataUseCase
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
    ) {
        sealed interface Outcome {
            data object Success : Outcome

            data class Failed(
                val cause: Throwable?,
            ) : Outcome
        }

        suspend operator fun invoke(
            type: CloudPurgeType,
            cutoffMillis: Long,
        ): Outcome =
            try {
                val result =
                    when (type) {
                        CloudPurgeType.CHATS -> cloudSyncPort.deleteAllChatsFromCloud(cutoffMillis)
                        CloudPurgeType.MEDIA -> cloudSyncPort.deleteAllMediaFromCloud(cutoffMillis)
                        CloudPurgeType.MEMORIES -> cloudSyncPort.deleteAllMemoriesFromCloud(cutoffMillis)
                        CloudPurgeType.ARTIFACTS -> cloudSyncPort.deleteAllArtifactsFromCloud(cutoffMillis)
                    }
                if (result.isSuccess) Outcome.Success else Outcome.Failed(result.exceptionOrNull())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Failed(e)
            }
    }
