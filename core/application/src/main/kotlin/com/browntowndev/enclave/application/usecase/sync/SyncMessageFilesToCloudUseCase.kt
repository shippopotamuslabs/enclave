package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.messageFileEntityId
import com.browntowndev.enclave.application.port.content.encryptBlobToManifest
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Uploads pending message files and deletes pending cloud deletions
 * (ENC-522). Storage/DAO internals live behind ports; the driving
 * worker owns origin verification and WorkManager mapping.
 *
 * ENC-1388: new uploads seal through the chunked user-content endpoints
 * and record a blob manifest in the existing `remote_url` metadata slot
 * (the same slot Firestore metadata sync already carries). Legacy staged
 * Storage URLs are no longer reused; a pending row re-seals as chunks.
 * CloudStoragePort remains only for legacy-object deletion (ENC-1389).
 */
class SyncMessageFilesToCloudUseCase
    @Inject
    constructor(
        private val syncPort: MessageFileCloudSyncPort,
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
            ) : Outcome
        }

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
            val pendingDeletions = syncPort.pendingDeletionIds()
            if (pendingUploads.isEmpty() && pendingDeletions.isEmpty()) return Outcome.NoWork

            val failures = mutableListOf<Throwable>()
            if (!uploadPendingFiles(expectedUid, pendingUploads, failures) ||
                !deletePendingFiles(expectedUid, pendingDeletions, failures)
            ) {
                return Outcome.Aborted
            }
            return Outcome.Completed(failures)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.isDeviceKeyAvailable()

        private suspend fun uploadPendingFiles(
            userId: String,
            pendingUploads: List<com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (file in pendingUploads) {
                if (!isSessionValid(userId)) return false
                try {
                    uploadOneFile(
                        file = file,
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

        /** Seals one pending file as chunks and records the manifest, or finalizes an already-recorded remote. */
        private suspend fun uploadOneFile(
            file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload,
            failures: MutableList<Throwable>,
        ) {
            if (isUnuploadable(file)) {
                syncPort.markFailed(file.id)
                return
            }
            val existingRemote = file.remoteUrl?.takeIf { it.isNotBlank() }
            if (existingRemote != null && file.content.isBlank()) {
                // Already uploaded (manifest or legacy URL recorded); finalize the row.
                syncPort.markUploaded(file.id, existingRemote)
                return
            }
            if (file.content.isBlank()) {
                // Staging-only row (a legacy staging URL but no content and
                // no remote): nothing can seal, so fail the row terminally
                // instead of re-failing it as pending on every run.
                failures +=
                    IllegalStateException(
                        "Nothing to upload for file ${file.id}: blank content with only a staging URL",
                    )
                syncPort.markFailed(file.id)
                return
            }
            val manifest =
                try {
                    userContentPort.encryptBlobToManifest(messageFileEntityId(file.id), decodeContent(file.content))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // No manifest is persisted on chunk failure: retriable.
                    failures += e
                    return
                }
            syncPort.markUploaded(file.id, manifest.encode())
        }

        private suspend fun deletePendingFiles(
            userId: String,
            pendingDeletions: List<String>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (id in pendingDeletions) {
                if (!isSessionValid(userId)) return false
                try {
                    // Legacy Storage object only; chunk envelopes have no
                    // delete endpoint (ENC-1389 owns their lifecycle).
                    cloudStoragePort.delete("users/$userId/files/$id")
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
