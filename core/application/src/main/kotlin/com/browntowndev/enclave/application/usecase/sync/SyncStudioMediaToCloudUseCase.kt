package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Uploads pending studio media and deletes pending cloud deletions
 * (ENC-522). Storage/DAO/encryption internals live behind ports; the
 * driving worker owns origin verification and WorkManager mapping.
 */
class SyncStudioMediaToCloudUseCase
    @Inject
    constructor(
        private val syncPort: StudioMediaCloudSyncPort,
        private val cloudStoragePort: CloudStoragePort,
        private val cryptoManager: CryptoManagerPort,
        private val userIdProvider: () -> String?,
    ) {
        sealed interface Outcome {
            data object Locked : Outcome

            data object NoWork : Outcome

            data object Aborted : Outcome

            data class Completed(
                val failures: List<Throwable>,
            ) : Outcome
        }

        suspend operator fun invoke(expectedUid: String): Outcome {
            if (!cryptoManager.hasCachedKey()) {
                return Outcome.Locked
            }
            val pendingUploads = syncPort.pendingUploads()
            val pendingDeletions = syncPort.pendingDeletionIds()
            if (pendingUploads.isEmpty() && pendingDeletions.isEmpty()) return Outcome.NoWork

            val failures = mutableListOf<Throwable>()
            if (!uploadPendingMedia(expectedUid, pendingUploads, failures) ||
                !deletePendingMedia(expectedUid, pendingDeletions, failures)
            ) {
                return Outcome.Aborted
            }
            return Outcome.Completed(failures)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.hasCachedKey()

        @Suppress("LoopWithTooManyJumpStatements")
        private suspend fun uploadPendingMedia(
            userId: String,
            pendingUploads: List<com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (media in pendingUploads) {
                if (!isSessionValid(userId)) return false
                uploadPendingMedium(userId = userId, media = media, failures = failures)
            }
            return true
        }

        private suspend fun uploadPendingMedium(
            userId: String,
            media: com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload,
            failures: MutableList<Throwable>,
        ) {
            try {
                val path = "users/$userId/media/${media.id}"
                var downloadUrl: String? = null
                val stagingRemoteUrl = media.stagingDownloadUrl
                if (!stagingRemoteUrl.isNullOrBlank()) {
                    if (cloudStoragePort.exists(path)) {
                        downloadUrl = stagingRemoteUrl
                    }
                }

                if (downloadUrl == null) {
                    val fileBytes = syncPort.readLocalMediaBytes(media.mediaUri)
                    if (fileBytes == null) {
                        // Surface instead of silently dropping the row to FAILED
                        // while the worker reports success (ENC-635).
                        failures += IllegalStateException("Local media file missing for upload ${media.id}: ${media.mediaUri}")
                        syncPort.markUploadFailed(media.id)
                        return
                    }
                    val encryptionResult =
                        cryptoManager.encryptBytes(
                            fileBytes,
                            VaultAadContexts.cloudBlob("StudioMediaEntity", media.id),
                        )
                    val failure = encryptionResult.exceptionOrNull()
                    if (failure != null) {
                        failures += failure
                        return
                    }
                    cloudStoragePort.uploadBytes(path, encryptionResult.getOrThrow())
                    downloadUrl = cloudStoragePort.downloadUrl(path)
                    syncPort.updateStagingUrl(media.id, downloadUrl)
                }

                syncPort.markUploaded(media.id, downloadUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += e
            }
        }

        private suspend fun deletePendingMedia(
            userId: String,
            pendingDeletions: List<String>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (id in pendingDeletions) {
                if (!isSessionValid(userId)) return false
                try {
                    cloudStoragePort.delete("users/$userId/media/$id")
                    syncPort.markCloudDeleted(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return true
        }
    }
