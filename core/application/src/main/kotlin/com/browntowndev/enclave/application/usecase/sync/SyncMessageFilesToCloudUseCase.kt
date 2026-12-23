package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Uploads pending message files and deletes pending cloud deletions
 * (ENC-522). Storage/DAO internals live behind ports; the driving
 * worker owns origin verification and WorkManager mapping.
 */
class SyncMessageFilesToCloudUseCase
    @Inject
    constructor(
        private val syncPort: MessageFileCloudSyncPort,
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
            if (!uploadPendingFiles(expectedUid, pendingUploads, failures) ||
                !deletePendingFiles(expectedUid, pendingDeletions, failures)
            ) {
                return Outcome.Aborted
            }
            return Outcome.Completed(failures)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.hasCachedKey()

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

        /** Uploads one pending file (or reuses its staged blob) and records the outcome. */
        private suspend fun uploadOneFile(
            file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload,
            userId: String,
            failures: MutableList<Throwable>,
        ) {
            if (isUnuploadable(file)) {
                syncPort.markFailed(file.id)
                return
            }

            val path = "users/$userId/files/${file.id}"
            var downloadUrl = stagedDownloadUrl(file = file, path = path)
            if (downloadUrl == null) {
                downloadUrl =
                    uploadAndStage(
                        file = file,
                        path = path,
                        failures = failures,
                    )
            }

            when {
                downloadUrl != null -> syncPort.markUploaded(file.id, downloadUrl)
                isNothingToUpload(file) ->
                    failures += IllegalStateException("Nothing to upload and no staging URL for file ${file.id}")

                else -> Unit
            }
        }

        /** Whether the file has neither content, a remote URL, nor a staged blob to reuse. */
        private fun isUnuploadable(file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload): Boolean =
            file.content.isBlank() && !file.hasRemoteUrl && file.stagingRemoteUrl == null

        /** Whether the file ended with neither local content uploaded nor a remote URL. */
        private fun isNothingToUpload(file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload): Boolean =
            file.content.isBlank() && !file.hasRemoteUrl

        /** The staged blob URL when the staged object still exists in cloud storage. */
        private suspend fun stagedDownloadUrl(
            file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload,
            path: String,
        ): String? =
            file.stagingRemoteUrl
                ?.takeIf { it.isNotBlank() }
                ?.takeIf { cloudStoragePort.exists(path) }

        /**
         * Encrypts and uploads the file content, stages the resulting URL, and returns it;
         * returns null for blank content or after recording an encryption failure.
         */
        private suspend fun uploadAndStage(
            file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload,
            path: String,
            failures: MutableList<Throwable>,
        ): String? {
            if (file.content.isBlank()) {
                return null
            }
            val encrypted =
                encryptOrNull(
                    fileBytes = decodeContent(file.content),
                    fileId = file.id,
                    failures = failures,
                ) ?: return null
            cloudStoragePort.uploadBytes(path, encrypted)
            val downloadUrl = cloudStoragePort.downloadUrl(path)
            syncPort.updateStagingUrl(file.id, downloadUrl)
            return downloadUrl
        }

        /** Decodes `BASE64:`-prefixed content, or takes the raw UTF-8 bytes otherwise. */
        private fun decodeContent(content: String): ByteArray =
            if (content.startsWith("BASE64:")) {
                java.util.Base64
                    .getMimeDecoder()
                    .decode(content.substring(7))
            } else {
                content.toByteArray(Charsets.UTF_8)
            }

        /** Encrypts [fileBytes], recording (and returning null on) an encryption failure. */
        private fun encryptOrNull(
            fileBytes: ByteArray,
            fileId: String,
            failures: MutableList<Throwable>,
        ): ByteArray? {
            val encryptionResult =
                cryptoManager.encryptBytes(
                    fileBytes,
                    VaultAadContexts.cloudBlob("MessageFileEntity", fileId),
                )
            val failure = encryptionResult.exceptionOrNull()
            if (failure != null) {
                failures += failure
                return null
            }
            return encryptionResult.getOrThrow()
        }

        private suspend fun deletePendingFiles(
            userId: String,
            pendingDeletions: List<String>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (id in pendingDeletions) {
                if (!isSessionValid(userId)) return false
                try {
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
