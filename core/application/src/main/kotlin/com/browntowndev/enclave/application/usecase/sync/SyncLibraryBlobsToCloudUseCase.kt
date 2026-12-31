package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.libraryBlobEntityId
import com.browntowndev.enclave.application.port.content.libraryPreviewEntityId
import com.browntowndev.enclave.application.port.content.encryptBlobToManifest
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobUpload
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Uploads pending `LibraryItem` binaries (media, documents, HTML, and previews)
 * and deletes pending cloud deletions under `users/{uid}/`.
 * Storage, DAO, and at-rest encryption live behind ports; the driving worker
 * owns origin verification and WorkManager mapping.
 *
 * ENC-1388: new uploads seal through the chunked user-content endpoints and
 * record a blob manifest in the existing remote-url metadata slots; the
 * device-key Firebase Storage path remains only for deleting legacy objects
 * (ENC-1389 owns legacy rewrite/deletion). Local cache files stay
 * device-key encrypted at rest, unchanged.
 */
class SyncLibraryBlobsToCloudUseCase
    @Inject
    constructor(
        private val syncPort: LibraryBlobUploadSyncPort,
        private val cloudStoragePort: CloudStoragePort,
        private val cryptoManager: CryptoManagerPort,
        private val userContentPort: UserContentPort,
        private val localDataOwner: LocalDataOwner,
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
            if (!cryptoManager.isDeviceKeyAvailable()) {
                return Outcome.Locked
            }
            // ENC-1387 pattern: verify the signed-in uid against the persisted
            // local-data owner BEFORE any server chunk-encrypt side effect.
            // A mismatch aborts fail-closed; the worker records the outcome.
            if (!isSessionValid(expectedUid) || localDataOwner.isAccountSwitch(expectedUid)) {
                return Outcome.Aborted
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

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.isDeviceKeyAvailable()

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
            val uploadedPrimaryManifest =
                if (item.remoteUrl.isNullOrBlank()) {
                    uploadPrimaryBlob(item = item, failures = runState.failures) ?: return true
                } else {
                    null
                }
            if (!isSessionValid(userId)) return false
            val uploadedPreviewManifest =
                if (!item.previewUri.isNullOrBlank() && item.remotePreviewUrl.isNullOrBlank()) {
                    uploadPreviewBlob(item = item, failures = runState.failures)
                } else {
                    null
                }
            if (!isSessionValid(userId)) return false
            if (uploadedPrimaryManifest != null) {
                syncPort.markUploaded(item.id, uploadedPrimaryManifest, uploadedPreviewManifest)
                runState.anyMetadataUpdated = true
            } else if (uploadedPreviewManifest != null) {
                syncPort.markPreviewUploaded(item.id, uploadedPreviewManifest)
                runState.anyMetadataUpdated = true
            }
            return true
        }

        private suspend fun uploadPrimaryBlob(
            item: PendingLibraryBlobUpload,
            failures: MutableList<Throwable>,
        ): String? {
            val fileBytes = syncPort.readLocalFileBytes(item.localUri)
            if (fileBytes == null) {
                failures += IllegalStateException("Local library file missing for upload ${item.id}: ${item.localUri}")
                syncPort.markUploadFailed(item.id)
                return null
            }
            return try {
                userContentPort.encryptBlobToManifest(libraryBlobEntityId(item.id), fileBytes).encode()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No manifest is persisted on any chunk failure: the entity
                // stays pending and a later run re-seals every chunk.
                failures += e
                null
            }
        }

        private suspend fun uploadPreviewBlob(
            item: PendingLibraryBlobUpload,
            failures: MutableList<Throwable>,
        ): String? {
            val previewUri = item.previewUri ?: return null
            val previewBytes = syncPort.readLocalFileBytes(previewUri)
            if (previewBytes == null) {
                failures += IllegalStateException("Local library preview missing for upload ${item.id}: $previewUri")
                return null
            }
            return try {
                userContentPort.encryptBlobToManifest(libraryPreviewEntityId(item.id), previewBytes).encode()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += e
                null
            }
        }

        private suspend fun deletePendingItems(
            userId: String,
            pendingDeletions: List<PendingLibraryBlobDeletion>,
            runState: RunState,
        ): Boolean {
            for (deletion in pendingDeletions) {
                if (!isSessionValid(userId)) return false
                try {
                    // Legacy Storage objects only: chunk envelopes have no
                    // delete endpoint (ENC-1389 owns their lifecycle).
                    cloudStoragePort.delete(syncPort.primaryBlobLocation(userId, deletion.id, deletion.sourceKind).path)
                    if (deletion.hasRemotePreview) {
                        cloudStoragePort.delete(syncPort.previewBlobLocation(userId, deletion.id).path)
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
