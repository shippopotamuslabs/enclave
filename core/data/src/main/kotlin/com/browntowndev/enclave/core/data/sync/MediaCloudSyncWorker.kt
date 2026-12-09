package com.browntowndev.enclave.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.core.data.local.StudioMediaDao
import com.browntowndev.enclave.core.data.security.AadContext
import com.browntowndev.enclave.core.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.security.CryptoManagerPort
import com.google.firebase.storage.FirebaseStorage
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.tasks.await
import java.io.File

@HiltWorker
class MediaCloudSyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val studioMediaDao: StudioMediaDao,
        private val storage: FirebaseStorage,
        private val loggingPort: LoggingPort,
        private val cryptoManager: CryptoManagerPort,
        private val userIdProvider: () -> String?,
        private val syncTrigger: CloudSyncTrigger,
        private val localEncryption: LocalDataEncryptionService,
        private val mediaStore: EncryptedMediaFileStore,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "MediaCloudSyncWorker"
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
                loggingPort.debug(TAG, "Vault locked; deferring media sync")
                return Result.retry()
            }

            val pendingUploads = studioMediaDao.getPendingUploads()
            val pendingDeletions = studioMediaDao.getPendingDeletions()
            if (pendingUploads.isEmpty() && pendingDeletions.isEmpty()) return Result.success()

            val failures = mutableListOf<Throwable>()
            if (!uploadPendingMedia(userId, pendingUploads, failures) ||
                !deletePendingMedia(userId, pendingDeletions, failures)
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
        private suspend fun uploadPendingMedia(
            userId: String,
            pendingUploads: List<com.browntowndev.enclave.core.data.local.StudioMediaEntity>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (media in pendingUploads) {
                if (!isSessionValid(userId)) {
                    loggingPort.warning(TAG, "Aborting media upload: auth or vault state changed")
                    return false
                }
                try {
                    val storageRef = storage.reference.child("users/$userId/media/${media.id}")
                    var downloadUrl: String? = null

                    val stagingRemoteUrl =
                        media.stagingRemoteUrl?.let {
                            localEncryption.decryptString(
                                it,
                                AadContext("StudioMediaEntity", "stagingRemoteUrl", media.id).toBytes(),
                            )
                        }
                    if (!stagingRemoteUrl.isNullOrBlank()) {
                        try {
                            storageRef.metadata.await()
                            downloadUrl = stagingRemoteUrl
                            loggingPort.debug(TAG, "Recovered from stagingRemoteUrl for media ${media.id}")
                        } catch (e: Exception) {
                            loggingPort.debug(
                                TAG,
                                "Staging URL present but metadata check failed for media ${media.id}, re-uploading. ${e.message}",
                            )
                        }
                    }

                    if (downloadUrl == null) {
                        val fileBytes =
                            if (media.mediaUri.startsWith("content://")) {
                                val androidUri = android.net.Uri.parse(media.mediaUri)
                                applicationContext.contentResolver.openInputStream(androidUri)?.use { it.readBytes() }
                                    ?: throw IllegalStateException("Unable to open content stream for ${media.mediaUri}")
                            } else {
                                val localFile = File(media.mediaUri.replace("file://", ""))
                                if (!localFile.exists()) {
                                    loggingPort.error(TAG, "Local file not found for media ${media.id}: ${media.mediaUri}")
                                    studioMediaDao.markUploadFailed(media.id)
                                    continue
                                }
                                // ENC-356 slice C: decrypt at-rest bytes in memory so the
                                // cloud encryptBytes below runs exactly once on plaintext.
                                // Locked/corrupt throw typed failures (caught -> failures, no upload).
                                mediaStore.readDecryptedOrNull(localFile)
                                    ?: throw IllegalStateException("Local file not found for media ${media.id}")
                            }

                        // ENC-356 slice D: bound to this media row; readers dual-read legacy
                        // null-AAD blobs until each blob is re-uploaded.
                        val encryptionResult =
                            cryptoManager.encryptBytes(
                                fileBytes,
                                AadContext("StudioMediaEntity", "cloudBlob", media.id).toBytes(),
                            )

                        if (encryptionResult.isFailure) {
                            loggingPort.error(TAG, "Encryption failed for media ${media.id}", encryptionResult.exceptionOrNull())
                            encryptionResult.exceptionOrNull()?.let { failures += it }
                            continue
                        }

                        val encryptedBytes = encryptionResult.getOrThrow()
                        loggingPort.debug(TAG, "Uploading to bucket: ${storage.reference.bucket}, path: users/$userId/media/${media.id}")
                        storageRef.putBytes(encryptedBytes).await()

                        downloadUrl = storageRef.downloadUrl.await().toString()
                        studioMediaDao.updateStagingUrl(
                            media.id,
                            localEncryption.encryptString(
                                downloadUrl,
                                AadContext("StudioMediaEntity", "stagingRemoteUrl", media.id).toBytes(),
                            ),
                        )
                    }

                    studioMediaDao.markUploaded(
                        media.id,
                        localEncryption.encryptString(
                            downloadUrl,
                            AadContext("StudioMediaEntity", "remoteUrl", media.id).toBytes(),
                        ),
                    )
                    loggingPort.debug(TAG, "Uploaded media ${media.id}")
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Failed to upload media ${media.id}", e)
                    failures += e
                }
            }
            return true
        }

        private suspend fun deletePendingMedia(
            userId: String,
            pendingDeletions: List<com.browntowndev.enclave.core.data.local.StudioMediaEntity>,
            failures: MutableList<Throwable>,
        ): Boolean {
            for (media in pendingDeletions) {
                if (!isSessionValid(userId)) {
                    loggingPort.warning(TAG, "Aborting media deletion: auth or vault state changed")
                    return false
                }
                try {
                    loggingPort.debug(TAG, "Deleting cloud media for ${media.id}")
                    val storageRef = storage.reference.child("users/$userId/media/${media.id}")
                    try {
                        storageRef.delete().await()
                    } catch (e: Exception) {
                        // If file doesn't exist, we consider it deleted
                        loggingPort.debug(TAG, "Cloud file already gone or error: ${e.message}")
                    }
                    studioMediaDao.markCloudDeleted(media.id)
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Failed to delete cloud media ${media.id}", e)
                    failures += e
                }
            }
            return true
        }
    }
