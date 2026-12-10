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

        @Suppress("LoopWithTooManyJumpStatements")
        private suspend fun uploadPendingFiles(
            userId: String,
            pendingUploads: List<com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (file in pendingUploads) {
                if (!isSessionValid(userId)) return false
                try {
                    if (file.content.isBlank() && !file.hasRemoteUrl && file.stagingRemoteUrl == null) {
                        syncPort.markFailed(file.id)
                        continue
                    }

                    val path = "users/$userId/files/${file.id}"
                    var downloadUrl: String? = null
                    val stagingRemoteUrl = file.stagingRemoteUrl
                    if (!stagingRemoteUrl.isNullOrBlank()) {
                        if (cloudStoragePort.exists(path)) {
                            downloadUrl = stagingRemoteUrl
                        }
                    }

                    if (downloadUrl == null && file.content.isNotBlank()) {
                        val fileBytes =
                            if (file.content.startsWith("BASE64:")) {
                                java.util.Base64
                                    .getMimeDecoder()
                                    .decode(file.content.substring(7))
                            } else {
                                file.content.toByteArray(Charsets.UTF_8)
                            }
                        val encryptionResult =
                            cryptoManager.encryptBytes(
                                fileBytes,
                                VaultAadContexts.cloudBlob("MessageFileEntity", file.id),
                            )
                        val failure = encryptionResult.exceptionOrNull()
                        if (failure != null) {
                            failures += failure
                            continue
                        }
                        cloudStoragePort.uploadBytes(path, encryptionResult.getOrThrow())
                        downloadUrl = cloudStoragePort.downloadUrl(path)
                        syncPort.updateStagingUrl(file.id, downloadUrl)
                    }

                    if (downloadUrl != null) {
                        syncPort.markUploaded(file.id, downloadUrl)
                    } else if (file.content.isBlank() && !file.hasRemoteUrl) {
                        failures += IllegalStateException("Nothing to upload and no staging URL for file ${file.id}")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return true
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
