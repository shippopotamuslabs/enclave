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
 * and deletes pending cloud deletions under `users/{uid}/`.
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
                val anyMetadataUpdated: Boolean = false,
            ) : Outcome
        }

        private class RunState(
            val failures: MutableList<Throwable> = mutableListOf(),
            var anyMetadataUpdated: Boolean = false,
        )

        suspend operator fun invoke(expectedUid: String): Outcome {
            if (!cryptoManager.hasCachedKey()) {
                return Outcome.Locked
            }
            val pendingUploads = syncPort.pendingUploads()
            val pendingDeletions = syncPort.pendingDeletions()
            if (pendingUploads.isEmpty() && pendingDeletions.isEmpty()) return Outcome.NoWork

            val runState = RunState()
            if (!uploadPendingItems(expectedUid, pendingUploads, runState) ||
                !deletePendingItems(expectedUid, pendingDeletions, runState)
            ) {
                return Outcome.Aborted
            }
            return Outcome.Completed(failures = runState.failures, anyMetadataUpdated = runState.anyMetadataUpdated)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.hasCachedKey()

        private suspend fun uploadPendingItems(
            userId: String,
            pendingUploads: List<PendingLibraryBlobUpload>,
            runState: RunState,
        ): Boolean {
            for (item in pendingUploads) {
                if (!isSessionValid(userId)) return false
                try {
                    if (!uploadOneItem(item = item, userId = userId, runState = runState)) {
                        return false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runState.failures += e
                }
            }
            return true
        }

        private suspend fun uploadOneItem(
            item: PendingLibraryBlobUpload,
            userId: String,
            runState: RunState,
        ): Boolean {
            val uploadedPrimaryUrl =
                if (item.remoteUrl.isNullOrBlank()) {
                    uploadPrimaryBlob(item = item, userId = userId, failures = runState.failures) ?: return true
                } else {
                    null
                }
            if (!isSessionValid(userId)) return false
            val uploadedPreviewUrl =
                if (!item.previewUri.isNullOrBlank() && item.remotePreviewUrl.isNullOrBlank()) {
                    uploadPreviewBlob(item = item, userId = userId, failures = runState.failures)
                } else {
                    null
                }
            if (!isSessionValid(userId)) return false
            if (uploadedPrimaryUrl != null) {
                syncPort.markUploaded(item.id, uploadedPrimaryUrl, uploadedPreviewUrl)
                runState.anyMetadataUpdated = true
            } else if (uploadedPreviewUrl != null) {
                syncPort.markPreviewUploaded(item.id, uploadedPreviewUrl)
                runState.anyMetadataUpdated = true
            }
            return true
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
            runState: RunState,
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
                    runState.failures += e
                }
            }
            return true
        }
    }
