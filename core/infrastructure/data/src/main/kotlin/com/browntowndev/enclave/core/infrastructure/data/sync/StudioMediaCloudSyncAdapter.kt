package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaEntity
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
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
        private val healer: SensitivePersistenceSelfHealer,
    ) : StudioMediaCloudSyncPort {
        // Persisted rows are encrypted at rest (saveMedia encrypts the whole
        // entity, mediaUri included): recover plaintext through the same
        // mapper the repository uses before handing URIs to the upload path
        // (ENC-635). Previously FAILED rows are requeued only when their
        // local bytes still exist, so a permanently missing file does not
        // retry forever.
        override suspend fun pendingUploads(): List<PendingStudioMediaUpload> {
            val pending = studioMediaDao.getPendingUploads().map { decrypt(it) }
            val recovered =
                studioMediaDao
                    .getFailedUploads()
                    .map { decrypt(it) }
                    .filter { hasLocalBytes(it.mediaUri) }
            return (pending + recovered).map { media ->
                PendingStudioMediaUpload(
                    id = media.id,
                    mediaUri = media.mediaUri,
                    stagingDownloadUrl = media.stagingRemoteUrl,
                )
            }
        }

        private fun decrypt(media: StudioMediaEntity): StudioMediaEntity = SensitiveEntityFieldEncryptors.decrypt(media, healer, null)

        private fun hasLocalBytes(mediaUri: String): Boolean =
            when {
                mediaUri.startsWith("content://") -> true
                mediaUri.startsWith("file://") -> File(mediaUri.removePrefix("file://")).exists()
                else -> File(mediaUri).exists()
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
