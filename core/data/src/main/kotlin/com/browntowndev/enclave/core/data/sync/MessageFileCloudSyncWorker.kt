package com.browntowndev.enclave.core.data.sync

import android.content.Context
import android.util.Base64
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.core.data.local.MessageFileDao
import com.browntowndev.enclave.core.data.security.AadContext
import com.browntowndev.enclave.core.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.security.CryptoManagerPort
import com.google.firebase.storage.FirebaseStorage
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.tasks.await

@HiltWorker
class MessageFileCloudSyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val messageFileDao: MessageFileDao,
        private val storage: FirebaseStorage,
        private val loggingPort: LoggingPort,
        private val cryptoManager: CryptoManagerPort,
        private val userIdProvider: () -> String?,
        private val syncTrigger: CloudSyncTrigger,
        private val localEncryption: LocalDataEncryptionService,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "MessageFileSyncWorker"
        }

        private fun isSessionValid(expectedUid: String): Boolean =
            userIdProvider() == expectedUid && cryptoManager.hasCachedKey()

        override suspend fun doWork(): Result {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                ) ?: return Result.failure()
            if (!cryptoManager.hasCachedKey()) {
                loggingPort.debug(TAG, "Vault locked; deferring file sync")
                return Result.retry()
            }

            val pendingUploads = messageFileDao.getPendingUploads()
            val pendingDeletions = messageFileDao.getPendingDeletions()
            if (pendingUploads.isEmpty() && pendingDeletions.isEmpty()) return Result.success()

            val failures = mutableListOf<Throwable>()
            if (!uploadPendingFiles(userId, pendingUploads, failures) ||
                !deletePendingFiles(userId, pendingDeletions, failures)
            ) {
                return Result.failure()
            }

            // Trigger metadata sync once at the end if we made progress
            if (failures.isEmpty()) {
                syncTrigger.triggerMetadata()
            }

            return failures.toWorkerResult()
        }

        @Suppress("LoopWithTooManyJumpStatements", "MaxLineLength")
        private suspend fun uploadPendingFiles(
            userId: String,
            pendingUploads: List<com.browntowndev.enclave.core.data.local.MessageFileEntity>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (file in pendingUploads) {
                if (!isSessionValid(userId)) {
                    loggingPort.warning(TAG, "Aborting file upload: auth or vault state changed")
                    return false
                }
                try {
                    val content =
                        file.content
                            .takeUnless { it.isBlank() }
                            ?.let {
                                localEncryption.decryptString(
                                    it,
                                    AadContext("MessageFileEntity", "content", file.id).toBytes(),
                                )
                            }.orEmpty()
                    val stagingRemoteUrl =
                        file.stagingRemoteUrl?.let {
                            localEncryption.decryptString(
                                it,
                                AadContext("MessageFileEntity", "stagingRemoteUrl", file.id).toBytes(),
                            )
                        }
                    if (content.isBlank() && file.remoteUrl == null && stagingRemoteUrl == null) {
                        loggingPort.error(TAG, "Empty content for file ${file.id}")
                        messageFileDao.updateStatus(file.id, "FAILED")
                        continue
                    }

                    val storageRef = storage.reference.child("users/$userId/files/${file.id}")
                    var downloadUrl: String? = null

                    if (!stagingRemoteUrl.isNullOrBlank()) {
                        try {
                            storageRef.metadata.await()
                            downloadUrl = stagingRemoteUrl
                            loggingPort.debug(TAG, "Recovered from stagingRemoteUrl for file ${file.id}")
                        } catch (e: Exception) {
                            loggingPort.debug(
                                TAG,
                                "Staging URL present but metadata check failed for file ${file.id}, re-uploading. ${e.message}",
                            )
                        }
                    }

                    if (downloadUrl == null && content.isNotBlank()) {
                        val fileBytes =
                            if (content.startsWith("BASE64:")) {
                                Base64.decode(content.substring(7), Base64.NO_WRAP)
                            } else {
                                content.toByteArray(Charsets.UTF_8)
                            }
                        // ENC-356 slice D: bound to this file row. No in-app download reader
                        // for users/{uid}/files blobs exists today (upload-only), so binding
                        // the write cannot strand a reader in this codebase.
                        val encryptionResult =
                            cryptoManager.encryptBytes(
                                fileBytes,
                                AadContext("MessageFileEntity", "cloudBlob", file.id).toBytes(),
                            )

                        if (encryptionResult.isFailure) {
                            loggingPort.error(TAG, "Encryption failed for file ${file.id}", encryptionResult.exceptionOrNull())
                            encryptionResult.exceptionOrNull()?.let { failures += it }
                            continue
                        }

                        val encryptedBytes = encryptionResult.getOrThrow()
                        loggingPort.debug(TAG, "Uploading to bucket: ${storage.reference.bucket}, path: users/$userId/files/${file.id}")
                        storageRef.putBytes(encryptedBytes).await()

                        downloadUrl = storageRef.downloadUrl.await().toString()
                        messageFileDao.updateStagingUrl(
                            file.id,
                            localEncryption.encryptString(
                                downloadUrl,
                                AadContext("MessageFileEntity", "stagingRemoteUrl", file.id).toBytes(),
                            ),
                        )
                    }

                    if (downloadUrl != null) {
                        messageFileDao.markUploaded(
                            file.id,
                            localEncryption.encryptString(
                                downloadUrl,
                                AadContext("MessageFileEntity", "remoteUrl", file.id).toBytes(),
                            ),
                        )
                        loggingPort.debug(TAG, "Uploaded file ${file.id}")
                    } else if (content.isBlank() && file.remoteUrl == null) {
                        // This should have been caught by the first check, but just in case
                        loggingPort.error(TAG, "Nothing to upload and no staging URL for file ${file.id}")
                        failures += IllegalStateException("Nothing to upload and no staging URL for file ${file.id}")
                    }
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Failed to upload file ${file.id}", e)
                    failures += e
                }
            }
            return true
        }

        private suspend fun deletePendingFiles(
            userId: String,
            pendingDeletions: List<com.browntowndev.enclave.core.data.local.MessageFileEntity>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (file in pendingDeletions) {
                if (!isSessionValid(userId)) {
                    loggingPort.warning(TAG, "Aborting file deletion: auth or vault state changed")
                    return false
                }
                try {
                    loggingPort.debug(TAG, "Deleting cloud file for ${file.id}")
                    val storageRef = storage.reference.child("users/$userId/files/${file.id}")
                    try {
                        storageRef.delete().await()
                    } catch (e: Exception) {
                        // If file doesn't exist, we consider it deleted
                        loggingPort.debug(TAG, "Cloud file already gone or error: ${e.message}")
                    }
                    messageFileDao.markCloudDeleted(file.id)
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Failed to delete cloud file ${file.id}", e)
                    failures += e
                }
            }
            return true
        }
    }
