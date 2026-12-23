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

        private suspend fun uploadPendingMedia(
            userId: String,
            pendingUploads: List<com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (media in pendingUploads) {
                if (!isSessionValid(userId)) return false
                try {
                    uploadOneMedia(
                        media = media,
                        userId = userId,
                        failures = failures,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return true
        }

        /** Uploads one pending media item (or reuses its staged blob) and records the outcome. */
        private suspend fun uploadOneMedia(
            media: com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload,
            userId: String,
            failures: MutableList<Throwable>,
        ) {
            val path = "users/$userId/media/${media.id}"
            var downloadUrl = stagedDownloadUrl(media = media, path = path)
            if (downloadUrl == null) {
                downloadUrl =
                    uploadAndStage(
                        media = media,
                        path = path,
                        failures = failures,
                    )
            }
            if (downloadUrl != null) {
                syncPort.markUploaded(media.id, downloadUrl)
            }
        }

        /** The staged blob URL when the staged object still exists in cloud storage. */
        private suspend fun stagedDownloadUrl(
            media: com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload,
            path: String,
        ): String? =
            media.stagingDownloadUrl
                ?.takeIf { it.isNotBlank() }
                ?.takeIf { cloudStoragePort.exists(path) }

        /**
         * Encrypts and uploads the local media bytes, stages the resulting URL, and returns it;
         * returns null after recording a missing-file or encryption failure.
         */
        private suspend fun uploadAndStage(
            media: com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload,
            path: String,
            failures: MutableList<Throwable>,
        ): String? {
            val fileBytes = syncPort.readLocalMediaBytes(media.mediaUri)
            if (fileBytes == null) {
                // Surface instead of silently dropping the row to FAILED
                // while the worker reports success (ENC-635).
                failures += IllegalStateException("Local media file missing for upload ${media.id}: ${media.mediaUri}")
                syncPort.markUploadFailed(media.id)
                return null
            }
            val encrypted =
                encryptOrNull(
                    fileBytes = fileBytes,
                    mediaId = media.id,
                    failures = failures,
                ) ?: return null
            cloudStoragePort.uploadBytes(path, encrypted)
            val downloadUrl = cloudStoragePort.downloadUrl(path)
            syncPort.updateStagingUrl(media.id, downloadUrl)
            return downloadUrl
        }

        /** Encrypts [fileBytes], recording (and returning null on) an encryption failure. */
        private fun encryptOrNull(
            fileBytes: ByteArray,
            mediaId: String,
            failures: MutableList<Throwable>,
        ): ByteArray? {
            val encryptionResult =
                cryptoManager.encryptBytes(
                    fileBytes,
                    VaultAadContexts.cloudBlob("StudioMediaEntity", mediaId),
                )
            val failure = encryptionResult.exceptionOrNull()
            if (failure != null) {
                failures += failure
                return null
            }
            return encryptionResult.getOrThrow()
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
