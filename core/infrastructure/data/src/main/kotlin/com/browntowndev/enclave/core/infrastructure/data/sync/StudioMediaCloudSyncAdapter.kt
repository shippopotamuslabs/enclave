package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** [StudioMediaCloudSyncPort] adapter over Room + local encryption (ENC-522). */
@Singleton
class StudioMediaCloudSyncAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val studioMediaDao: StudioMediaDao,
        private val localEncryption: LocalDataEncryptionService,
        private val mediaStore: EncryptedMediaFileStore,
    ) : StudioMediaCloudSyncPort {
        override suspend fun pendingUploads(): List<PendingStudioMediaUpload> =
            studioMediaDao.getPendingUploads().map { media ->
                PendingStudioMediaUpload(
                    id = media.id,
                    mediaUri = media.mediaUri,
                    stagingDownloadUrl =
                        media.stagingRemoteUrl?.let {
                            localEncryption.decryptString(
                                it,
                                AadContext("StudioMediaEntity", "stagingRemoteUrl", media.id).toBytes(),
                            )
                        },
                )
            }

        override suspend fun pendingDeletionIds(): List<String> = studioMediaDao.getPendingDeletions().map { it.id }

        override suspend fun readLocalMediaBytes(mediaUri: String): ByteArray? =
            if (mediaUri.startsWith("content://")) {
                val androidUri = Uri.parse(mediaUri)
                context.contentResolver.openInputStream(androidUri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to open content stream for $mediaUri")
            } else {
                val localFile = File(mediaUri.replace("file://", ""))
                if (!localFile.exists()) {
                    null
                } else {
                    // ENC-356 slice C: decrypt at-rest bytes in memory so the
                    // cloud encrypt step runs exactly once on plaintext.
                    mediaStore.readDecryptedOrNull(localFile)
                        ?: throw IllegalStateException("Local file not found for $mediaUri")
                }
            }

        override suspend fun markUploadFailed(id: String) {
            studioMediaDao.markUploadFailed(id)
        }

        override suspend fun updateStagingUrl(
            id: String,
            plainUrl: String,
        ) {
            studioMediaDao.updateStagingUrl(
                id,
                localEncryption.encryptString(
                    plainUrl,
                    AadContext("StudioMediaEntity", "stagingRemoteUrl", id).toBytes(),
                ),
            )
        }

        override suspend fun markUploaded(
            id: String,
            plainRemoteUrl: String,
        ) {
            studioMediaDao.markUploaded(
                id,
                localEncryption.encryptString(
                    plainRemoteUrl,
                    AadContext("StudioMediaEntity", "remoteUrl", id).toBytes(),
                ),
            )
        }

        override suspend fun markCloudDeleted(id: String) {
            studioMediaDao.markCloudDeleted(id)
        }
    }
