package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.repository.LibraryCloudBlobPaths
import com.browntowndev.enclave.application.port.repository.LibraryCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobUpload
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Uploads pending `LibraryItem` binaries (media, documents, HTML, and previews)
 * and deletes pending cloud deletions under `users/{uid}/` (ENC-1087).
 * Storage, DAO, and at-rest encryption live behind ports; the driving worker
 * owns origin verification and WorkManager mapping.
 */
class SyncLibraryBlobsToCloudUseCase
    @Inject
    constructor(
        private val syncPort: LibraryCloudSyncPort,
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
            val pendingDeletions = syncPort.pendingDeletions()
            if (pendingUploads.isEmpty() && pendingDeletions.isEmpty()) return Outcome.NoWork

            val failures = mutableListOf<Throwable>()
            if (!uploadPendingItems(expectedUid, pendingUploads, failures) ||
                !deletePendingItems(expectedUid, pendingDeletions, failures)
            ) {
                return Outcome.Aborted
            }
            return Outcome.Completed(failures)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.hasCachedKey()

        private suspend fun uploadPendingItems(
            userId: String,
            pendingUploads: List<PendingLibraryBlobUpload>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (item in pendingUploads) {
                if (!isSessionValid(userId)) return false
                try {
                    uploadOneItem(item = item, userId = userId, failures = failures)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return true
        }

        private suspend fun uploadOneItem(
            item: PendingLibraryBlobUpload,
            userId: String,
            failures: MutableList<Throwable>,
        ) {
            val uploadedPrimaryUrl =
                if (item.remoteUrl.isNullOrBlank()) {
                    uploadPrimaryBlob(item = item, userId = userId, failures = failures) ?: return
                } else {
                    null
                }
            val uploadedPreviewUrl =
                if (!item.previewUri.isNullOrBlank() && item.remotePreviewUrl.isNullOrBlank()) {
                    uploadPreviewBlob(item = item, userId = userId, failures = failures)
                } else {
                    null
                }
            if (uploadedPrimaryUrl != null) {
                syncPort.markUploaded(item.id, uploadedPrimaryUrl, uploadedPreviewUrl)
            } else if (uploadedPreviewUrl != null) {
                syncPort.markPreviewUploaded(item.id, uploadedPreviewUrl)
            }
        }

        private suspend fun uploadPrimaryBlob(
            item: PendingLibraryBlobUpload,
            userId: String,
            failures: MutableList<Throwable>,
        ): String? {
            val path = LibraryCloudBlobPaths.primaryBlobPath(userId, item.id, item.sourceKind)
            val staged =
                item.stagingDownloadUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.takeIf { cloudStoragePort.exists(path) }
            if (staged != null) return staged
            val fileBytes = syncPort.readLocalFileBytes(item.localUri)
            if (fileBytes == null) {
                failures += IllegalStateException("Local library file missing for upload ${item.id}: ${item.localUri}")
                syncPort.markUploadFailed(item.id)
                return null
            }
            val encrypted =
                encryptOrNull(
                    fileBytes = fileBytes,
                    aad = LibraryCloudBlobPaths.primaryBlobAad(item.id, item.sourceKind),
                    failures = failures,
                ) ?: return null
            cloudStoragePort.uploadBytes(path, encrypted)
            val downloadUrl = cloudStoragePort.downloadUrl(path)
            syncPort.updateStagingUrl(item.id, downloadUrl)
            return downloadUrl
        }

        private suspend fun uploadPreviewBlob(
            item: PendingLibraryBlobUpload,
            userId: String,
            failures: MutableList<Throwable>,
        ): String? {
            val previewUri = item.previewUri ?: return null
            val previewBytes = syncPort.readLocalFileBytes(previewUri)
            if (previewBytes == null) {
                failures += IllegalStateException("Local library preview missing for upload ${item.id}: $previewUri")
                return null
            }
            val encrypted =
                encryptOrNull(
                    fileBytes = previewBytes,
                    aad = LibraryCloudBlobPaths.previewBlobAad(item.id),
                    failures = failures,
                ) ?: return null
            val previewPath = LibraryCloudBlobPaths.previewBlobPath(userId, item.id)
            cloudStoragePort.uploadBytes(previewPath, encrypted)
            return cloudStoragePort.downloadUrl(previewPath)
        }

        private fun encryptOrNull(
            fileBytes: ByteArray,
            aad: ByteArray,
            failures: MutableList<Throwable>,
        ): ByteArray? {
            val encryptionResult = cryptoManager.encryptBytes(fileBytes, aad)
            val failure = encryptionResult.exceptionOrNull()
            if (failure != null) {
                failures += failure
                return null
            }
            return encryptionResult.getOrThrow()
        }

        private suspend fun deletePendingItems(
            userId: String,
            pendingDeletions: List<PendingLibraryBlobDeletion>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (deletion in pendingDeletions) {
                if (!isSessionValid(userId)) return false
                try {
                    cloudStoragePort.delete(LibraryCloudBlobPaths.primaryBlobPath(userId, deletion.id, deletion.sourceKind))
                    if (deletion.hasRemotePreview) {
                        cloudStoragePort.delete(LibraryCloudBlobPaths.previewBlobPath(userId, deletion.id))
                    }
                    syncPort.markCloudDeleted(deletion.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return true
        }
    }
